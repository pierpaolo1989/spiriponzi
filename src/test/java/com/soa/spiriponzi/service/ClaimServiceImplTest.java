package com.soa.spiriponzi.service;

import com.soa.spiriponzi.model.Claim;
import com.soa.spiriponzi.model.User;
import com.soa.spiriponzi.model.UserStats;
import com.soa.spiriponzi.exception.ClaimException;
import com.soa.spiriponzi.repository.ClaimRepository;
import com.soa.spiriponzi.repository.UserRepository;
import com.soa.spiriponzi.repository.UserStatsRepository;
import com.soa.spiriponzi.repository.WithdrawRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ClaimServiceImplTest {

    private ClaimRepository claimRepository;
    private UserRepository userRepository;
    private UserStatsRepository userStatsRepository;
    private WithdrawRepository withdrawRepository;
    private ClaimServiceImpl claimService;

    @BeforeEach
    void setUp() {
        claimRepository = mock(ClaimRepository.class);
        userRepository = mock(UserRepository.class);
        userStatsRepository = mock(UserStatsRepository.class);
        withdrawRepository = mock(WithdrawRepository.class);
        claimService = new ClaimServiceImpl(claimRepository, userRepository, userStatsRepository, withdrawRepository);
        org.mockito.Mockito.when(claimRepository.save(any(Claim.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void gameClaimProgressStartsAtZeroWithoutCreatingStats() {
        String email = "player@example.com";
        when(userStatsRepository.findByUserEmail(email)).thenReturn(Optional.empty());

        var progress = claimService.getGameClaimProgress(email);

        assertEquals(0, progress.activeSeconds());
        assertEquals(3600, progress.remainingSeconds());
        assertEquals(false, progress.claimReady());
        verify(userStatsRepository, never()).save(any(UserStats.class));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void claimCooldownReturnsSecondsFromServerSideTimestamp() {
        String email = "player@example.com";
        UserStats stats = UserStats.builder().lastRequest(LocalDateTime.now().minusMinutes(30)).build();
        when(userStatsRepository.findByUserEmail(email)).thenReturn(Optional.of(stats));

        long remaining = claimService.getClaimCooldownSeconds(email);

        assertEquals(1800, remaining);
    }

    @Test
    void claimCooldownIsZeroWhenNoRecentClaimExists() {
        String email = "player@example.com";
        UserStats stats = UserStats.builder().lastRequest(LocalDateTime.now().minusHours(2)).build();
        when(userStatsRepository.findByUserEmail(email)).thenReturn(Optional.of(stats));

        assertEquals(0, claimService.getClaimCooldownSeconds(email));
    }

    @Test
    void dailyClaimPointsCoverTheCurrentMonthAndAggregateClaimReversals() {
        String email = "player@example.com";
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();
        LocalDateTime monthStart = today.withDayOfMonth(1).atStartOfDay();
        Claim firstClaim = Claim.builder()
                .dateRequest(monthStart.plusHours(12))
                .amount(10)
                .build();
        Claim reversal = Claim.builder()
                .dateRequest(monthStart.plusHours(13))
                .amount(-3)
                .build();
        Claim currentDayClaim = Claim.builder()
                .dateRequest(today.atStartOfDay())
                .amount(5)
                .build();
        when(claimRepository.findByUserEmailAndDateRequestBetweenOrderByDateRequestAsc(
                eq(email), any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(List.of(firstClaim, reversal, currentDayClaim));

        var points = claimService.findDailyClaimPointsForCurrentMonth(email);

        assertEquals(today.getDayOfMonth(), points.size());
        assertEquals(1, points.get(0).day());
        assertEquals(today.getDayOfMonth() == 1 ? 12.0 : 7.0, points.get(0).points(), 0.001);
        assertEquals(today.getDayOfMonth() == 1 ? 12.0 : 5.0,
                points.get(points.size() - 1).points(), 0.001);
        if (today.getDayOfMonth() > 2) {
            assertEquals(0.0, points.get(1).points(), 0.001);
        }
    }

    @Test
    void firstClaimCreditsPointsAndIncrementsClaimCountWhenLastRequestIsNull() {
        String email = "player@example.com";
        User user = User.builder().id(1L).email(email).build();
        UserStats stats = UserStats.builder()
                .annualPoints(1000)
                .monthlyPoints(1000)
                .numberOfClaims(0)
                .build();
        when(userRepository.findByEmail(email)).thenReturn(user);
        when(userStatsRepository.findWithLockByUserEmail(email)).thenReturn(Optional.of(stats));

        var result = claimService.startClaim(email);

        Claim claim = captureSavedClaim();
        assertEquals(claim.getId(), result.getId());
        assertEquals(claim.getAmount(), result.getAmount());
        assertEquals(claim.getDateRequest(), result.getDate());
        assertEquals(user, claim.getUser());
        assertEquals(1000 + claim.getAmount(), stats.getAnnualPoints());
        assertEquals(1000 + claim.getAmount(), stats.getMonthlyPoints());
        assertEquals(1, stats.getNumberOfClaims());
        assertEquals(claim.getDateRequest(), stats.getLastRequest());
        verify(userStatsRepository).save(stats);
    }

    @Test
    void claimDuringCooldownDoesNotPersistAClaim() {
        String email = "player@example.com";
        UserStats stats = UserStats.builder().lastRequest(LocalDateTime.now().minusMinutes(30)).build();
        when(userRepository.findByEmail(email)).thenReturn(User.builder().email(email).build());
        when(userStatsRepository.findWithLockByUserEmail(email)).thenReturn(Optional.of(stats));

        assertThrows(ClaimException.class, () -> claimService.startClaim(email));

        verify(claimRepository, never()).save(any(Claim.class));
        verify(userStatsRepository, never()).save(stats);
    }

    @Test
    void gameClaimAwardsFiftyPointsAfterActivePlayAndResetsProgress() {
        String email = "player@example.com";
        LocalDateTime now = LocalDateTime.now();
        User user = User.builder().id(1L).email(email).build();
        UserStats stats = UserStats.builder()
                .annualPoints(300)
                .monthlyPoints(25)
                .numberOfClaims(4)
                .withdrawals(1)
                .lastRequest(now.minusMinutes(2))
                .gamePlaySeconds(3600)
                .lastGameClaimAt(now.minusHours(1))
                .build();
        when(userStatsRepository.findWithLockByUserEmail(email)).thenReturn(Optional.of(stats));
        when(userRepository.findByEmail(email)).thenReturn(user);
        when(withdrawRepository.countByUserEmailAndStatusIn(email, java.util.List.of("APPROVED", "COMPLETED")))
                .thenReturn(1L);

        var result = claimService.startGameClaim(email);

        assertEquals(350, result.getAnnualPoints());
        assertEquals(75, result.getMonthlyPoints());
        assertEquals(5, result.getNumberOfClaims());
        assertEquals(1, result.getWithdrawals());
        assertEquals(50, captureSavedClaim().getAmount());
        assertEquals(0, stats.getGamePlaySeconds());
        assertNull(stats.getLastGameActivityAt());
        assertThrows(ResponseStatusException.class, () -> claimService.startGameClaim(email));
        verify(userStatsRepository).save(stats);
    }

    @Test
    void gameClaimResetsMonthlyPointsForANewMonth() {
        String email = "player@example.com";
        User user = User.builder().id(1L).email(email).build();
        UserStats stats = UserStats.builder()
                .annualPoints(300)
                .monthlyPoints(25)
                .numberOfClaims(4)
                .lastRequest(LocalDateTime.now().minusMonths(2))
                .gamePlaySeconds(3600)
                .lastGameClaimAt(LocalDateTime.now().minusMonths(2))
                .build();
        when(userStatsRepository.findWithLockByUserEmail(email)).thenReturn(Optional.of(stats));
        when(userRepository.findByEmail(email)).thenReturn(user);

        var result = claimService.startGameClaim(email);

        assertEquals(50, result.getMonthlyPoints());
        assertEquals(350, result.getAnnualPoints());
    }

    @Test
    void gameClaimIsRejectedUntilSixtyMinutesOfActivePlay() {
        String email = "player@example.com";
        UserStats stats = UserStats.builder().gamePlaySeconds(3599).build();
        when(userStatsRepository.findWithLockByUserEmail(email)).thenReturn(Optional.of(stats));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> claimService.startGameClaim(email)
        );

        assertEquals(429, exception.getStatusCode().value());
        verify(claimRepository, never()).save(any(Claim.class));
        verify(userRepository, never()).findByEmail(email);
    }

    @Test
    void gameClaimWithoutActivePlayIsRejectedWithoutStartingCooldown() {
        String email = "player@example.com";
        UserStats stats = UserStats.builder().build();
        when(userStatsRepository.findWithLockByUserEmail(email)).thenReturn(Optional.of(stats));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> claimService.startGameClaim(email));

        assertEquals(429, exception.getStatusCode().value());
        assertNull(stats.getLastGameClaimAt());
        verify(userStatsRepository, never()).save(stats);
        verify(claimRepository, never()).save(any(Claim.class));
    }

    @Test
    void gameActivityCountsOnlyValidSpacedActionsForTheActiveMode() {
        String email = "player@example.com";
        UserStats stats = UserStats.builder()
                .gamePlaySeconds(100)
                .activeGameMode("stocks")
                .lastGameActivityAt(LocalDateTime.now().minusSeconds(10))
                .build();
        when(userStatsRepository.findWithLockByUserEmail(email)).thenReturn(Optional.of(stats));

        var progress = claimService.recordGameActivity(email, "stocks", "up");

        assertEquals(110, progress.activeSeconds());
        assertEquals("stocks", stats.getActiveGameMode());
        verify(userStatsRepository).save(stats);
    }

    @Test
    void firstGameActionStartsActivityWithoutCreditingElapsedTime() {
        String email = "player@example.com";
        UserStats stats = UserStats.builder().build();
        when(userStatsRepository.findWithLockByUserEmail(email)).thenReturn(Optional.of(stats));

        var progress = claimService.recordGameActivity(email, "crypto", "down");

        assertEquals(0, progress.activeSeconds());
        assertEquals("crypto", stats.getActiveGameMode());
        assertNotNull(stats.getLastGameActivityAt());
        assertNotNull(stats.getLastGameClaimAt());
    }

    @Test
    void gameActivityDoesNotCountLongIdleGapsOrModeChanges() {
        String email = "player@example.com";
        UserStats stats = UserStats.builder()
                .gamePlaySeconds(100)
                .activeGameMode("stocks")
                .lastGameActivityAt(LocalDateTime.now().minusSeconds(31))
                .build();
        when(userStatsRepository.findWithLockByUserEmail(email)).thenReturn(Optional.of(stats));

        var afterIdle = claimService.recordGameActivity(email, "stocks", "down");
        assertEquals(100, afterIdle.activeSeconds());

        var afterModeChange = claimService.recordGameActivity(email, "crypto", "up");
        assertEquals(100, afterModeChange.activeSeconds());
        assertEquals("crypto", stats.getActiveGameMode());
    }

    @Test
    void gameActivityRejectsUnknownGameOrDirection() {
        assertThrows(ResponseStatusException.class,
                () -> claimService.recordGameActivity("player@example.com", "iframe", "up"));
        assertThrows(ResponseStatusException.class,
                () -> claimService.recordGameActivity("player@example.com", "stocks", "hold"));
        verify(userStatsRepository, never()).findWithLockByUserEmail("player@example.com");
    }

    @Test
    void runnerGameActivityStartsActivePlayTracking() {
        String email = "player@example.com";
        UserStats stats = UserStats.builder().gamePlaySeconds(120).build();
        when(userStatsRepository.findWithLockByUserEmail(email)).thenReturn(Optional.of(stats));

        var progress = claimService.recordGameActivity(email, "runner", "up");

        assertEquals(120, progress.activeSeconds());
        assertEquals("runner", stats.getActiveGameMode());
        assertNotNull(stats.getLastGameActivityAt());
        verify(userStatsRepository).save(stats);
    }

    @Test
    void runnerCoinCreditsOnePointAndPersistsClaimWhileRunnerIsActive() {
        String email = "player@example.com";
        User user = User.builder().id(1L).email(email).build();
        UserStats stats = UserStats.builder()
                .annualPoints(100)
                .monthlyPoints(20)
                .numberOfClaims(3)
                .activeGameMode("runner")
                .lastGameActivityAt(LocalDateTime.now().minusSeconds(10))
                .build();
        when(userStatsRepository.findWithLockByUserEmail(email)).thenReturn(Optional.of(stats));
        when(userRepository.findByEmail(email)).thenReturn(user);
        when(claimRepository.existsByUserEmailAndDateRequestBetween(
                eq(email), any(LocalDateTime.class), any(LocalDateTime.class))).thenReturn(true);

        var result = claimService.awardRunnerCoin(email);

        Claim claim = captureSavedClaim();
        assertEquals(1, claim.getAmount());
        assertEquals(user, claim.getUser());
        assertEquals(101, stats.getAnnualPoints());
        assertEquals(21, stats.getMonthlyPoints());
        assertEquals(4, stats.getNumberOfClaims());
        assertNotNull(stats.getLastRunnerCoinAwardAt());
        assertEquals(101, result.getAnnualPoints());
        assertEquals(21, result.getMonthlyPoints());
        verify(userStatsRepository).save(stats);
    }

    @Test
    void runnerCoinAwardRequiresRecentRunnerActivity() {
        String email = "player@example.com";
        UserStats stats = UserStats.builder()
                .activeGameMode("stocks")
                .lastGameActivityAt(LocalDateTime.now())
                .build();
        when(userStatsRepository.findWithLockByUserEmail(email)).thenReturn(Optional.of(stats));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> claimService.awardRunnerCoin(email));

        assertEquals(409, exception.getStatusCode().value());
        verify(claimRepository, never()).save(any(Claim.class));
        verify(userStatsRepository, never()).save(stats);
    }

    @Test
    void runnerCoinAwardEnforcesFiveSecondCooldown() {
        String email = "player@example.com";
        UserStats stats = UserStats.builder()
                .activeGameMode("runner")
                .lastGameActivityAt(LocalDateTime.now())
                .lastRunnerCoinAwardAt(LocalDateTime.now().minusSeconds(3))
                .build();
        when(userStatsRepository.findWithLockByUserEmail(email)).thenReturn(Optional.of(stats));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> claimService.awardRunnerCoin(email));

        assertEquals(429, exception.getStatusCode().value());
        verify(claimRepository, never()).save(any(Claim.class));
        verify(userStatsRepository, never()).save(stats);
    }

    @Test
    void gameClaimProgressReadDoesNotLockOrCreateStats() {
        String email = "player@example.com";
        when(userStatsRepository.findByUserEmail(email)).thenReturn(Optional.empty());

        assertEquals(0, claimService.getGameClaimProgress(email).activeSeconds());
        verify(userStatsRepository, never()).findWithLockByUserEmail(email);
        verify(userStatsRepository, never()).save(any(UserStats.class));
        verify(userRepository, never()).save(any(User.class));
    }

    private Claim captureSavedClaim() {
        var captor = org.mockito.ArgumentCaptor.forClass(Claim.class);
        verify(claimRepository).save(captor.capture());
        return captor.getValue();
    }
}
