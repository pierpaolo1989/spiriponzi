package com.soa.spiriponzi.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.mail.MailException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.context.event.EventListener;

import com.soa.spiriponzi.model.PromoCode;
import com.soa.spiriponzi.model.User;
import com.soa.spiriponzi.repository.ClaimRepository;
import com.soa.spiriponzi.repository.PromoCodeRedemptionRepository;
import com.soa.spiriponzi.repository.UserRepository;

import jakarta.mail.MessagingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@ConditionalOnProperty(name = "app.weekly-recap.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class WeeklyRecapEmailJob {
    private static final ZoneId SCHEDULE_ZONE = ZoneId.of("Europe/Rome");
    private static final LocalTime SEND_TIME = LocalTime.of(17, 0);
    private static final DateTimeFormatter PROMO_EXPIRY_FORMAT =
            DateTimeFormatter.ofPattern("MMMM d, yyyy 'at' h:mm a z", Locale.ENGLISH);

    private final ClaimRepository claimRepository;
    private final PromoCodeRedemptionRepository redemptionRepository;
    private final UserRepository userRepository;
    private final PromoCodeService promoCodeService;
    private final EmailService emailService;
    private final UserService userService;
    private final Clock clock;

    @Value("${app.public-base-url:https://www.spiriponzi.cloud}")
    private String publicBaseUrl;

    @EventListener(ApplicationReadyEvent.class)
    public void prepareWeeklyPromoCode() {
        LocalDate weekStartingOn = nextRecapWeekStartingOn();
        promoCodeService.createWeeklyRecapCode(weekStartingOn);
        log.info("Weekly recap promo code prepared for week starting {}", weekStartingOn);
    }

    @Scheduled(cron = "0 0 17 * * SUN", zone = "Europe/Rome")
    public void sendWeeklyRecaps() {
        LocalDate weekStartingOn = currentWeekStartingOn();
        LocalDate sunday = weekStartingOn.plusDays(6);
        LocalDateTime start = toServerLocalDateTime(weekStartingOn, LocalTime.MIDNIGHT);
        LocalDateTime end = toServerLocalDateTime(sunday, SEND_TIME);
        Map<Long, Double> weeklyPoints = findWeeklyPoints(start, end);
        int deletedPromoCodes = promoCodeService.deleteExpiredWeeklyRecapCodes();
        if (deletedPromoCodes > 0) {
            log.info("Deleted {} expired weekly recap promo codes", deletedPromoCodes);
        }
        PromoCode promoCode = promoCodeService.createWeeklyRecapCode(weekStartingOn);
        String promoExpiry = promoCode.getExpiresAt().atZone(SCHEDULE_ZONE).format(PROMO_EXPIRY_FORMAT);

        String baseUrl = publicBaseUrl.replaceAll("/+$", "");
        String promotionsUrl = UriComponentsBuilder.fromUriString(baseUrl)
                .path("/promotions")
                .build()
                .toUriString();

        int sent = 0;
        int failed = 0;
        for (User user : userRepository.findAllByEnabledTrueOrderByIdAsc()) {
            String referralCode = userService.getOrCreateReferralCode(user.getId());
            String referralUrl = UriComponentsBuilder.fromUriString(baseUrl)
                    .path("/affiliate/click/{code}")
                    .buildAndExpand(referralCode)
                    .toUriString();
            String points = BigDecimal.valueOf(weeklyPoints.getOrDefault(user.getId(), 0.0))
                    .stripTrailingZeros()
                    .toPlainString();
            try {
                emailService.sendWeeklyRecapEmail(
                        user.getEmail(), weekStartingOn.toString(), points, promoCode.getCode(), promoExpiry,
                        promotionsUrl, referralUrl);
                sent++;
            } catch (MessagingException | MailException exception) {
                failed++;
                log.error("Could not send weekly recap email to user id {}", user.getId(), exception);
            }
        }
        log.info("Weekly recap for {} sent to {} confirmed users; {} emails failed",
                weekStartingOn, sent, failed);
    }

    private LocalDate currentWeekStartingOn() {
        return LocalDate.now(clock.withZone(SCHEDULE_ZONE)).with(DayOfWeek.MONDAY);
    }

    private LocalDate nextRecapWeekStartingOn() {
        LocalDate weekStartingOn = currentWeekStartingOn();
        Instant scheduledSendAt = weekStartingOn.plusDays(6).atTime(SEND_TIME)
                .atZone(SCHEDULE_ZONE).toInstant();
        return clock.instant().isBefore(scheduledSendAt) ? weekStartingOn : weekStartingOn.plusWeeks(1);
    }

    private Map<Long, Double> findWeeklyPoints(LocalDateTime start, LocalDateTime end) {
        Map<Long, Double> pointsByUser = new HashMap<>();
        claimRepository.findWeeklyPointsForEnabledUsers(start, end)
                .forEach(total -> pointsByUser.merge(total.getUserId(), total.getPoints(), Double::sum));
        redemptionRepository.findWeeklyRedeemedPointsForEnabledUsers(start, end)
                .forEach(total -> pointsByUser.merge(
                        total.getUserId(), total.getPoints().doubleValue(), Double::sum));
        return pointsByUser;
    }

    private LocalDateTime toServerLocalDateTime(LocalDate date, LocalTime time) {
        return date.atTime(time)
                .atZone(SCHEDULE_ZONE)
                .withZoneSameInstant(ZoneId.systemDefault())
                .toLocalDateTime();
    }
}
