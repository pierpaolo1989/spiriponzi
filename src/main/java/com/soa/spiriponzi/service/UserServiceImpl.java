package com.soa.spiriponzi.service;


import com.soa.spiriponzi.dto.*;
import com.soa.spiriponzi.exception.ClaimException;
import com.soa.spiriponzi.model.*;
import com.soa.spiriponzi.repository.*;
import com.soa.spiriponzi.model.enums.WithdrawStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserServiceImpl implements UserService {

    private static final int REFERRAL_REWARD = 1000;
    private static final Duration PASSWORD_RESET_TOKEN_TTL = Duration.ofMinutes(30);
    private static final Duration EMAIL_VERIFICATION_TOKEN_TTL = Duration.ofHours(24);
    private static final Duration ACTIVATION_EMAIL_COOLDOWN = Duration.ofMinutes(1);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final EmailVerificationTokenRepository emailVerificationTokenRepository;
    private final UserStatsRepository userStatsRepository;
    private final ClaimRepository claimRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final AdRepository adRepository;
    private final UserAdRepository userAdRepository;
    private final WithdrawRepository withdrawRepository;

    @Value("${app.public-base-url:https://www.spiriponzi.cloud}")
    private String publicBaseUrl;

    @Override
    @Transactional
    public void saveUser(UserDto userDto) {
        createUser(userDto.getEmail(), passwordEncoder.encode(userDto.getPassword()), null, userDto.getReferralCode());
    }

    @Override
    @Transactional
    public boolean activateAccount(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }

        EmailVerificationToken verificationToken = emailVerificationTokenRepository
                .findWithLockByTokenHash(hashToken(token)).orElse(null);
        if (verificationToken == null) {
            return false;
        }
        if (!verificationToken.getExpiresAt().isAfter(LocalDateTime.now())) {
            emailVerificationTokenRepository.delete(verificationToken);
            return false;
        }

        User user = verificationToken.getUser();
        if (!user.isEnabled()) {
            user.setEnabled(true);
            userRepository.save(user);
            rewardReferral(user);
        }
        emailVerificationTokenRepository.delete(verificationToken);
        return true;
    }

    @Override
    @Transactional
    public void resendActivationEmail(String email) {
        if (email == null || email.isBlank()) {
            return;
        }
        User user = userRepository.findByEmail(email.trim());
        if (user == null) {
            return;
        }
        userRepository.findWithLockById(user.getId()).ifPresent(this::resendActivationEmail);
    }

    @Override
    @Transactional
    public ActivationEmailResendResult resendActivationEmailForAdmin(Long userId) {
        User user = userRepository.findWithLockById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        return resendActivationEmail(user);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isActivationEmailCoolingDown(Long userId) {
        LocalDateTime now = LocalDateTime.now();
        return emailVerificationTokenRepository.findByUserId(userId)
                .map(token -> isActivationEmailCoolingDown(token, now))
                .orElse(false);
    }

    private ActivationEmailResendResult resendActivationEmail(User user) {
        if (user.isEnabled()) {
            return ActivationEmailResendResult.ALREADY_ACTIVATED;
        }
        LocalDateTime now = LocalDateTime.now();
        EmailVerificationToken existingToken = emailVerificationTokenRepository.findByUserId(user.getId())
                .orElse(null);
        if (isActivationEmailCoolingDown(existingToken, now)) {
            return ActivationEmailResendResult.COOLDOWN;
        }
        sendActivationEmail(user);
        return ActivationEmailResendResult.SENT;
    }

    private boolean isActivationEmailCoolingDown(EmailVerificationToken token, LocalDateTime now) {
        return token != null
                && token.getCreatedAt().isAfter(now.minus(ACTIVATION_EMAIL_COOLDOWN))
                && token.getExpiresAt().isAfter(now);
    }

    @Override
    @Transactional
    public User signInWithGoogle(String subject, String email, boolean registering, String referralCode) {
        return userRepository.findByGoogleSubject(subject).orElseGet(() -> {
            if (!registering) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Please register with Google first");
            }
            if (userRepository.existsByEmailIgnoreCase(email)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists");
            }
            byte[] randomPassword = new byte[32];
            SECURE_RANDOM.nextBytes(randomPassword);
                return createUser(email, passwordEncoder.encode(Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(randomPassword)), subject, referralCode);
        });
    }

    private User createUser(String email, String encodedPassword, String googleSubject, String referralCode) {
        User referrer = findReferrer(referralCode);
        User user = new User();
        user.setEmail(email);
        user.setPassword(encodedPassword);
        user.setGoogleSubject(googleSubject);
        user.setEnabled(false);
        user.setReferralCode(generateReferralCode());
        user.setReferredBy(referrer);
        Role role = roleRepository.findByName("ROLE_USER");
        if (role == null){
            role = checkRoleExist();
        }
        user.setRoles(Arrays.asList(role));
        //User stats
        var userStats = new UserStats();
        userStats.setNumberOfClaims(0);
        userStats.setMonthlyPoints(0);
        userStats.setAnnualPoints(0);
        userStatsRepository.save(userStats);
        user.setUserStats(userStats);
        userRepository.save(user);

        sendActivationEmail(user);
        return user;
    }

    private void rewardReferral(User user) {
        if (user.getReferredBy() == null) {
            return;
        }
        UserStats userStats = userStatsRepository.findWithLockByUserEmail(user.getEmail())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "User has no coin balance"
                ));
        UserStats referrerStats = userStatsRepository.findWithLockByUserEmail(user.getReferredBy().getEmail())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "Referrer has no coin balance"
                ));
        userStats.setAnnualPoints(userStats.getAnnualPoints() + REFERRAL_REWARD);
        userStats.setMonthlyPoints(userStats.getMonthlyPoints() + REFERRAL_REWARD);
        referrerStats.setAnnualPoints(referrerStats.getAnnualPoints() + REFERRAL_REWARD);
        referrerStats.setMonthlyPoints(referrerStats.getMonthlyPoints() + REFERRAL_REWARD);
        userStatsRepository.save(userStats);
        userStatsRepository.save(referrerStats);
        LocalDateTime rewardedAt = LocalDateTime.now();
        claimRepository.save(Claim.builder()
                .user(user)
                .dateRequest(rewardedAt)
                .amount(REFERRAL_REWARD)
                .build());
        claimRepository.save(Claim.builder()
                .user(user.getReferredBy())
                .dateRequest(rewardedAt)
                .amount(REFERRAL_REWARD)
                .build());
    }

    private void sendActivationEmail(User user) {
        byte[] randomBytes = new byte[32];
        SECURE_RANDOM.nextBytes(randomBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);

        EmailVerificationToken verificationToken = new EmailVerificationToken();
        verificationToken.setTokenHash(hashToken(token));
        verificationToken.setUser(user);
        verificationToken.setCreatedAt(LocalDateTime.now());
        verificationToken.setExpiresAt(LocalDateTime.now().plus(EMAIL_VERIFICATION_TOKEN_TTL));
        emailVerificationTokenRepository.deleteAllByUserId(user.getId());
        emailVerificationTokenRepository.save(verificationToken);

        String activationUrl = UriComponentsBuilder.fromUriString(publicBaseUrl.replaceAll("/+$", ""))
                .path("/activate")
                .queryParam("token", token)
                .build()
                .toUriString();
        try {
            emailService.sendActivationEmail(user.getEmail(), activationUrl);
        } catch (jakarta.mail.MessagingException | java.io.IOException | freemarker.template.TemplateException e) {
            throw new IllegalStateException("Unable to send account activation email", e);
        }
    }

    @Override
    public boolean isValidReferralCode(String referralCode) {
        if (referralCode == null || referralCode.isBlank()) {
            return true;
        }
        return userRepository.findByReferralCode(normalizeReferralCode(referralCode)).isPresent();
    }

    @Override
    @Transactional
    public String getOrCreateReferralCode(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (user.getReferralCode() == null || user.getReferralCode().isBlank()) {
            user.setReferralCode(generateReferralCode());
            userRepository.save(user);
        }
        return user.getReferralCode();
    }

    private User findReferrer(String referralCode) {
        if (referralCode == null || referralCode.isBlank()) {
            return null;
        }
        return userRepository.findByReferralCode(normalizeReferralCode(referralCode))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid referral code"));
    }

    private String normalizeReferralCode(String referralCode) {
        return referralCode.trim().toUpperCase(Locale.ROOT);
    }

    private String generateReferralCode() {
        for (int attempt = 0; attempt < 5; attempt++) {
            String code = UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
            if (!userRepository.existsByReferralCode(code)) {
                return code;
            }
        }
        throw new IllegalStateException("Could not generate a unique referral code");
    }
    
    @Override
    public void updateUser(UpdateUserDto userDto) {
        var user = userRepository.findByEmail(userDto.getEmail());
        user.setBtcWallet(userDto.getBtcWallet());
        user.setEthWallet(userDto.getEthWallet());
        user.setPaypalEmail(userDto.getPaypalEmail() == null || userDto.getPaypalEmail().isBlank()
                ? null : userDto.getPaypalEmail().trim());
        userRepository.save(user);
    }

    @Override
    public User findByEmail(String email) {
        User user = userRepository.findByEmail(email);
        if (user != null && user.getUserStats() != null) {
            user.getUserStats().setWithdrawals(countApprovedWithdrawals(email));
        }
        return user;
    }

    @Override
    public List<UserDto> findAllUsers() {
        List<User> users = userRepository.findAll();
        return users.stream().map(this::convertEntityToDto)
                .collect(Collectors.toList());
    }

    private UserDto convertEntityToDto(User user){
        UserDto userDto = new UserDto();
        userDto.setEmail(user.getEmail());
        return userDto;
    }

    private Role checkRoleExist() {
        Role role = new Role();
        role.setName("ROLE_USER");
        return roleRepository.save(role);
    }

	@Override
	public UserStats findStatsByEmail(String email) {
		UserStats stats = userStatsRepository.findByUserEmail(email).orElse(null);
		if (stats != null) {
			stats.setWithdrawals(countApprovedWithdrawals(email));
		}
		return stats;
	}

    private int countApprovedWithdrawals(String email) {
        long count = withdrawRepository.countByUserEmailAndStatusIn(email,
                List.of(WithdrawStatus.APPROVED.name(), WithdrawStatus.COMPLETED.name()));
        return Math.toIntExact(count);
    }

	@Override
	@Transactional
	public void recoverPassword(RecoverPasswordDto password) {
		User user = userRepository.findByEmail(password.getEmail().trim());
		if (user == null) {
			return;
		}

		byte[] randomBytes = new byte[32];
		SECURE_RANDOM.nextBytes(randomBytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);

		PasswordResetToken resetToken = new PasswordResetToken();
		resetToken.setTokenHash(hashToken(token));
		resetToken.setUser(user);
		resetToken.setExpiresAt(LocalDateTime.now().plus(PASSWORD_RESET_TOKEN_TTL));

		passwordResetTokenRepository.deleteAllByUserId(user.getId());
		passwordResetTokenRepository.save(resetToken);

		String resetUrl = UriComponentsBuilder.fromUriString(publicBaseUrl)
				.path("/reset-password")
				.queryParam("token", token)
				.build()
				.toUriString();
		try {
			emailService.sendPasswordResetEmail(user.getEmail(), resetUrl);
		} catch (jakarta.mail.MessagingException | java.io.IOException | freemarker.template.TemplateException e) {
			throw new IllegalStateException("Unable to send password reset email", e);
		}
	}

	@Override
	@Transactional(readOnly = true)
	public boolean isPasswordResetTokenValid(String token) {
		if (token == null || token.isBlank()) {
			return false;
		}
		return passwordResetTokenRepository.findByTokenHash(hashToken(token))
				.filter(resetToken -> resetToken.getExpiresAt().isAfter(LocalDateTime.now()))
				.isPresent();
	}

	@Override
	@Transactional
	public boolean resetPassword(String token, String newPassword) {
		if (token == null || token.isBlank()) {
			return false;
		}

		PasswordResetToken resetToken = passwordResetTokenRepository
				.findWithLockByTokenHash(hashToken(token))
				.orElse(null);
		if (resetToken == null) {
			return false;
		}
		if (!resetToken.getExpiresAt().isAfter(LocalDateTime.now())) {
			passwordResetTokenRepository.delete(resetToken);
			return false;
		}

		User user = resetToken.getUser();
		user.setPassword(passwordEncoder.encode(newPassword));
		userRepository.save(user);
		passwordResetTokenRepository.deleteAllByUserId(user.getId());
		return true;
	}

	private String hashToken(String token) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(token.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is not available", e);
		}
	}

    @Override
    public List<ADDto> findAdsByUser(Long userId) {
        List<Object[]> results = adRepository.findAdsWithCompletionStatus(userId);

        return results.stream()
                .map(row -> {
                    Ad ad = (Ad) row[0];
                    boolean completed = (Boolean) row[1];
                    ADDto dto = new ADDto();
                    dto.setId(ad.getId());
                    dto.setUrl(ad.getUrl());
                    dto.setTitle(ad.getTitle());
                    dto.setTimer(ad.getTimer());
                    dto.setReward(ad.getReward());
                    dto.setCompleted(completed);
                    dto.setActive(ad.isActive());
                    return dto;
                })
                .toList();
    }

    @Override
    @Transactional
    public void createUserAd(User user, Long idAd) {
        var ad = adRepository.findWithLockById(idAd)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ad not found"));
        if (!ad.isActive() || ad.isDeleted()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ad is not available");
        }
        if (ad.getProposer() != null && ad.getProposer().getId().equals(user.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot surf your own ad");
        }
        double reward = ad.getReward();
        if (!Double.isFinite(reward) || reward <= 0
                || reward > Integer.MAX_VALUE
                || BigDecimal.valueOf(reward).stripTrailingZeros().scale() > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ad reward must be a positive whole number of points");
        }
        if (ad.getProposer() != null
                && (!Double.isFinite(ad.getBudget()) || ad.getBudget() < reward)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ad budget is exhausted");
        }
        LocalDate today = LocalDate.now();
        if (userAdRepository.existsByAdIdAndUserIdAndCompletedAt(ad.getId(), user.getId(), today)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You have already viewed this ad today");
        }

        UserAd userAd = new UserAd();
        userAd.setAd(ad);
        userAd.setUser(user);
        userAd.setCompletedAt(today);

        //Update user stats
        UserStats userStats = userStatsRepository.findWithLockByUserEmail(user.getEmail())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "User has no point balance"));
        int amount = BigDecimal.valueOf(reward).intValueExact();
        LocalDateTime lastRequest = userStats.getLastRequest();
        if (lastRequest == null
                || (lastRequest.getYear() == today.getYear() && lastRequest.getMonth() == today.getMonth())) {
            userStats.setMonthlyPoints(userStats.getMonthlyPoints() + amount);
        } else {
            userStats.setMonthlyPoints(amount);
        }
        userStats.setAnnualPoints(userStats.getAnnualPoints() + amount);
        userStatsRepository.save(userStats);
        if (ad.getProposer() != null) {
            ad.setBudget(BigDecimal.valueOf(ad.getBudget())
                    .subtract(BigDecimal.valueOf(reward))
                    .doubleValue());
            adRepository.save(ad);
        }
        userAdRepository.save(userAd);
    }
}