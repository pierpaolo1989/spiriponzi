package com.soa.spiriponzi.service;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.mail.MailException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.context.event.EventListener;

import com.soa.spiriponzi.model.PromoCode;
import com.soa.spiriponzi.model.User;
import com.soa.spiriponzi.repository.UserRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@ConditionalOnProperty(name = "app.weekly-recap.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class WeeklyRecapEmailJob {
    private static final ZoneId SCHEDULE_ZONE = ZoneId.of("Europe/Rome");
    private static final LocalTime SEND_TIME = LocalTime.of(17, 0);

    private final UserRepository userRepository;
    private final PromoCodeService promoCodeService;
    private final EmailService emailService;
    private final WeeklyRecapCampaignService recapCampaignService;
    private final Clock clock;

    @EventListener(ApplicationReadyEvent.class)
    public void prepareWeeklyPromoCode() {
        LocalDate weekStartingOn = nextRecapWeekStartingOn();
        promoCodeService.createWeeklyRecapCode(weekStartingOn);
        log.info("Weekly recap promo code prepared for week starting {}", weekStartingOn);
    }

    @Scheduled(cron = "0 0 17 * * SUN", zone = "Europe/Rome")
    public void sendWeeklyRecaps() {
        WeeklyRecapCampaignService.Campaign campaign = recapCampaignService.prepareCurrentWeek();

        int sent = 0;
        int failed = 0;
        for (User user : userRepository.findAllByEnabledTrueOrderByIdAsc()) {
            WeeklyRecapCampaignService.RecapValues values = recapCampaignService.forUser(user, campaign);
            try {
                emailService.sendWeeklyRecapEmail(
                        user.getEmail(), values.weekStartingOn(), values.pointsEarned(), values.promoCode(),
                        values.promoCodeExpiresAt(), values.promotionsUrl(), values.referralUrl());
                sent++;
            } catch (jakarta.mail.MessagingException | MailException exception) {
                failed++;
                log.error("Could not send weekly recap email to user id {}", user.getId(), exception);
            }
        }
        log.info("Weekly recap for {} sent to {} confirmed users; {} emails failed",
                campaign.weekStartingOn(), sent, failed);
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

}
