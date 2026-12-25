package com.soa.spiriponzi.service;

import java.time.LocalDateTime;
import java.time.Duration;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.soa.spiriponzi.dto.ClaimDto;
import com.soa.spiriponzi.dto.DailyClaimPointDto;
import com.soa.spiriponzi.dto.GameClaimProgressDto;
import com.soa.spiriponzi.dto.UserStatsDto;
import com.soa.spiriponzi.exception.ClaimException;
import com.soa.spiriponzi.model.Claim;
import com.soa.spiriponzi.model.User;
import com.soa.spiriponzi.model.UserStats;
import com.soa.spiriponzi.repository.ClaimRepository;
import com.soa.spiriponzi.repository.UserRepository;
import com.soa.spiriponzi.repository.UserStatsRepository;
import com.soa.spiriponzi.repository.WithdrawRepository;
import com.soa.spiriponzi.model.enums.WithdrawStatus;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ClaimServiceImpl implements ClaimService {

	private static final int GAME_CLAIM_AMOUNT = 50;
	private static final int RUNNER_COIN_POINTS = 1;
	private static final long GAME_CLAIM_INTERVAL_SECONDS = 60 * 60;
	private static final long RUNNER_COIN_MIN_GAP_SECONDS = 5;
	private static final long GAME_ACTIVITY_MIN_GAP_SECONDS = 5;
	private static final long GAME_ACTIVITY_MAX_GAP_SECONDS = 30;
	private static final Set<String> GAME_MODES = Set.of("stocks", "crypto", "runner");
	private static final Set<String> GAME_DIRECTIONS = Set.of("up", "down");

	private final ClaimRepository claimRepository;
	private final UserRepository userRepository;
	private final UserStatsRepository userStatsRepository;
	private final WithdrawRepository withdrawRepository;

	@Override
	@Transactional
	public ClaimDto startClaim(String email) {
		User user = userRepository.findByEmail(email);
		if (user == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
		}

		UserStats userStats = userStatsRepository.findWithLockByUserEmail(email)
				.orElseGet(() -> {
					UserStats newStats = new UserStats();
					newStats.setUser(user);
					userStatsRepository.save(newStats);
					user.setUserStats(newStats);
					userRepository.save(user);
					return newStats;
				});
		LocalDateTime now = LocalDateTime.now();
		if (userStats.getLastRequest() != null
				&& now.isBefore(userStats.getLastRequest().plusHours(1))) {
			throw new ClaimException("You can claim once every hour");
		}

		int amount = new Random().nextInt(99) + 1;
		Claim claim = Claim.builder()
				.user(user)
				.dateRequest(now)
				.amount(amount)
				.build();

		if (userStats.getLastRequest() == null || isInCurrentMonth(userStats.getLastRequest(), now)) {
			userStats.setMonthlyPoints(userStats.getMonthlyPoints() + amount);
		} else {
			userStats.setMonthlyPoints(amount);
		}
		userStats.setNumberOfClaims(userStats.getNumberOfClaims() + 1);
		userStats.setAnnualPoints(userStats.getAnnualPoints() + amount);
		userStats.setLastRequest(now);

		Claim savedClaim = claimRepository.save(claim);
		userStatsRepository.save(userStats);
		return ClaimDto.builder()
				.id(savedClaim.getId())
				.amount(savedClaim.getAmount())
				.date(savedClaim.getDateRequest())
				.build();
	}

	@Override
	@Transactional(readOnly = true)
	public long getClaimCooldownSeconds(String email) {
		return userStatsRepository.findByUserEmail(email)
				.map(UserStats::getLastRequest)
				.map(lastRequest -> secondsUntil(lastRequest, 3600))
				.orElse(0L);
	}

	@Override
	@Transactional
	public GameClaimProgressDto getGameClaimProgress(String email) {
		return userStatsRepository.findByUserEmail(email)
				.map(this::gameClaimProgress)
				.orElseGet(() -> gameClaimProgress(null));
	}

	@Override
	@Transactional
	public GameClaimProgressDto recordGameActivity(String email, String gameMode, String direction) {
		if (gameMode == null || direction == null
				|| !GAME_MODES.contains(gameMode) || !GAME_DIRECTIONS.contains(direction)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid game activity");
		}

		UserStats userStats = getOrCreateLockedStats(email);
		int activeSeconds = gamePlaySeconds(userStats);
		if (activeSeconds >= GAME_CLAIM_INTERVAL_SECONDS) {
			clearGameActivity(userStats);
			userStatsRepository.save(userStats);
			return gameClaimProgress(userStats);
		}

		LocalDateTime now = LocalDateTime.now();
		LocalDateTime lastActivity = userStats.getLastGameActivityAt();
		if (!gameMode.equals(userStats.getActiveGameMode()) || lastActivity == null) {
			userStats.setActiveGameMode(gameMode);
			userStats.setLastGameActivityAt(now);
			if (userStats.getLastGameClaimAt() == null) {
				userStats.setLastGameClaimAt(now);
			}
		} else {
			long elapsedSeconds = Duration.between(lastActivity, now).getSeconds();
			if (elapsedSeconds < 0 || elapsedSeconds > GAME_ACTIVITY_MAX_GAP_SECONDS) {
				userStats.setLastGameActivityAt(now);
			} else if (elapsedSeconds >= GAME_ACTIVITY_MIN_GAP_SECONDS) {
				userStats.setGamePlaySeconds((int) Math.min(
						GAME_CLAIM_INTERVAL_SECONDS, activeSeconds + elapsedSeconds));
				userStats.setLastGameActivityAt(now);
			}
		}

		userStatsRepository.save(userStats);
		if (gamePlaySeconds(userStats) >= GAME_CLAIM_INTERVAL_SECONDS) {
			clearGameActivity(userStats);
			userStatsRepository.save(userStats);
		}
		return gameClaimProgress(userStats);
	}

	@Override
	@Transactional
	public void stopGameActivity(String email) {
		userStatsRepository.findWithLockByUserEmail(email).ifPresent(userStats -> {
			if (userStats.getLastGameActivityAt() != null || userStats.getActiveGameMode() != null) {
				clearGameActivity(userStats);
				userStatsRepository.save(userStats);
			}
		});
	}

	@Override
	@Transactional(noRollbackFor = ResponseStatusException.class)
	public UserStatsDto startGameClaim(String email) {
		UserStats userStats = getOrCreateLockedStats(email);
		LocalDateTime now = LocalDateTime.now();
		LocalDateTime lastGameClaimAt = userStats.getLastGameClaimAt();
		if (gamePlaySeconds(userStats) < GAME_CLAIM_INTERVAL_SECONDS) {
			throw new ResponseStatusException(
					HttpStatus.TOO_MANY_REQUESTS, "Complete 60 minutes of active gameplay before claiming");
		}

		User user = userRepository.findByEmail(email);
		if (user == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
		}

		Claim claim = Claim.builder()
				.user(user)
				.dateRequest(now)
				.amount(GAME_CLAIM_AMOUNT)
				.build();
		claimRepository.save(claim);

		boolean hasPointsThisMonth = isInCurrentMonth(userStats.getLastRequest(), now)
				|| isInCurrentMonth(lastGameClaimAt, now);
		userStats.setMonthlyPoints(hasPointsThisMonth
				? userStats.getMonthlyPoints() + GAME_CLAIM_AMOUNT
				: GAME_CLAIM_AMOUNT);
		userStats.setAnnualPoints(userStats.getAnnualPoints() + GAME_CLAIM_AMOUNT);
		userStats.setNumberOfClaims(userStats.getNumberOfClaims() + 1);
		userStats.setLastGameClaimAt(now);
		userStats.setGamePlaySeconds(0);
		clearGameActivity(userStats);
		userStatsRepository.save(userStats);

		return userStatsDto(email, userStats);
	}

	@Override
	@Transactional
	public UserStatsDto awardRunnerCoin(String email) {
		UserStats userStats = getOrCreateLockedStats(email);
		LocalDateTime now = LocalDateTime.now();
		LocalDateTime lastActivityAt = userStats.getLastGameActivityAt();
		long activityAgeSeconds = lastActivityAt == null
				? -1 : Duration.between(lastActivityAt, now).getSeconds();
		if (!"runner".equals(userStats.getActiveGameMode())
				|| activityAgeSeconds < 0 || activityAgeSeconds > GAME_ACTIVITY_MAX_GAP_SECONDS) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Runner activity is not active");
		}

		LocalDateTime lastAwardAt = userStats.getLastRunnerCoinAwardAt();
		if (lastAwardAt != null
				&& Duration.between(lastAwardAt, now).getSeconds() < RUNNER_COIN_MIN_GAP_SECONDS) {
			throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
					"Wait before collecting another Spiriponzi Coin");
		}

		User user = userRepository.findByEmail(email);
		if (user == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
		}

		LocalDateTime monthStart = now.toLocalDate().withDayOfMonth(1).atStartOfDay();
		boolean hasPointsThisMonth = claimRepository.existsByUserEmailAndDateRequestBetween(
				email, monthStart, now);
		claimRepository.save(Claim.builder()
				.user(user)
				.dateRequest(now)
				.amount(RUNNER_COIN_POINTS)
				.build());

		userStats.setAnnualPoints(Math.addExact(userStats.getAnnualPoints(), RUNNER_COIN_POINTS));
		userStats.setMonthlyPoints(hasPointsThisMonth
				? Math.addExact(userStats.getMonthlyPoints(), RUNNER_COIN_POINTS)
				: RUNNER_COIN_POINTS);
		userStats.setNumberOfClaims(Math.addExact(userStats.getNumberOfClaims(), 1));
		userStats.setLastRunnerCoinAwardAt(now);
		userStatsRepository.save(userStats);

		return userStatsDto(email, userStats);
	}

	private UserStats getOrCreateLockedStats(String email) {
		Optional<UserStats> existingStats = userStatsRepository.findWithLockByUserEmail(email);
		if (existingStats.isPresent()) {
			return existingStats.get();
		}

		User user = userRepository.findByEmail(email);
		if (user == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
		}
		user = userRepository.findWithLockById(user.getId())
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
		existingStats = userStatsRepository.findWithLockByUserEmail(email);
		if (existingStats.isPresent()) {
			return existingStats.get();
		}
		UserStats userStats = new UserStats();
		userStats.setUser(user);
		userStatsRepository.save(userStats);
		user.setUserStats(userStats);
		userRepository.save(user);
		return userStats;
	}

	private GameClaimProgressDto gameClaimProgress(UserStats userStats) {
		long activeSeconds = userStats == null
				? 0 : Math.min(GAME_CLAIM_INTERVAL_SECONDS, gamePlaySeconds(userStats));
		long remainingSeconds = GAME_CLAIM_INTERVAL_SECONDS - activeSeconds;
		return new GameClaimProgressDto(
				activeSeconds, GAME_CLAIM_INTERVAL_SECONDS, remainingSeconds, remainingSeconds == 0);
	}

	private UserStatsDto userStatsDto(String email, UserStats userStats) {
		return UserStatsDto.builder()
				.annualPoints(userStats.getAnnualPoints())
				.monthlyPoints(userStats.getMonthlyPoints())
				.numberOfClaims(userStats.getNumberOfClaims())
				.withdrawals(Math.toIntExact(withdrawRepository.countByUserEmailAndStatusIn(email,
						List.of(WithdrawStatus.APPROVED.name(), WithdrawStatus.COMPLETED.name()))))
				.lastRequest(userStats.getLastRequest())
				.build();
	}

	private int gamePlaySeconds(UserStats userStats) {
		return userStats.getGamePlaySeconds() == null ? 0 : Math.max(0, userStats.getGamePlaySeconds());
	}

	private void clearGameActivity(UserStats userStats) {
		userStats.setLastGameActivityAt(null);
		userStats.setActiveGameMode(null);
	}

	private long secondsUntil(LocalDateTime start, long intervalSeconds) {
		return secondsUntil(start, intervalSeconds, LocalDateTime.now());
	}

	private long secondsUntil(LocalDateTime start, long intervalSeconds, LocalDateTime now) {
		long millisecondsRemaining = Duration.between(now, start.plusSeconds(intervalSeconds)).toMillis();
		return millisecondsRemaining <= 0 ? 0 : (millisecondsRemaining + 999) / 1000;
	}

	private boolean isInCurrentMonth(LocalDateTime date, LocalDateTime now) {
		return date != null && date.getYear() == now.getYear() && date.getMonth() == now.getMonth();
	}

	@Override
	public List<ClaimDto> findByUser(String email) {
		List<Claim> claims = claimRepository.findTop10ByUserEmailOrderByDateRequestDesc(email);
		return claims.stream().map(obj -> {
			return ClaimDto.builder()
					.amount(obj.getAmount())
					.date(obj.getDateRequest())
					.id(obj.getId())
					.build();
		}).collect(Collectors.toList());
	}

	@Override
	@Transactional(readOnly = true)
	public List<DailyClaimPointDto> findDailyClaimPointsForCurrentMonth(String email) {
		LocalDateTime now = LocalDateTime.now();
		LocalDate today = now.toLocalDate();
		LocalDateTime monthStart = today.withDayOfMonth(1).atStartOfDay();
		Map<Integer, BigDecimal> pointsByDay = new HashMap<>();
		for (Claim claim : claimRepository.findByUserEmailAndDateRequestBetweenOrderByDateRequestAsc(
				email, monthStart, now)) {
			int day = claim.getDateRequest().getDayOfMonth();
			pointsByDay.merge(day, BigDecimal.valueOf(claim.getAmount()), BigDecimal::add);
		}

		return IntStream.rangeClosed(1, today.getDayOfMonth())
				.mapToObj(day -> new DailyClaimPointDto(
						day, pointsByDay.getOrDefault(day, BigDecimal.ZERO).doubleValue()))
				.toList();
	}

}