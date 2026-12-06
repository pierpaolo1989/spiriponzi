package com.soa.spiriponzi.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import com.soa.spiriponzi.model.PromoCode;
import com.soa.spiriponzi.model.User;
import com.soa.spiriponzi.repository.ClaimRepository;
import com.soa.spiriponzi.repository.PromoCodeRedemptionRepository;
import com.soa.spiriponzi.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.InOrder;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WeeklyRecapEmailJobTest {
    private static final ZoneId ROME = ZoneId.of("Europe/Rome");
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-12-06T15:00:00Z"), ZoneOffset.UTC);

    @Test
    void preparesThisWeeksPromoCodeWhenApplicationStarts() {
        PromoCodeService promoCodeService = mock(PromoCodeService.class);
        EmailService emailService = mock(EmailService.class);
        WeeklyRecapEmailJob job = new WeeklyRecapEmailJob(
                mock(ClaimRepository.class),
                mock(PromoCodeRedemptionRepository.class),
                mock(UserRepository.class),
                promoCodeService,
                emailService,
                mock(UserService.class),
                CLOCK);

        job.prepareWeeklyPromoCode();

        verify(promoCodeService).createWeeklyRecapCode(LocalDate.of(2026, 11, 30));
        verifyNoInteractions(emailService);
    }

    @Test
    void preparesNextWeeksCodeIfApplicationStartsAfterTheScheduledEmail() {
        PromoCodeService promoCodeService = mock(PromoCodeService.class);
        WeeklyRecapEmailJob job = new WeeklyRecapEmailJob(
                mock(ClaimRepository.class),
                mock(PromoCodeRedemptionRepository.class),
                mock(UserRepository.class),
                promoCodeService,
                mock(EmailService.class),
                mock(UserService.class),
                Clock.fixed(Instant.parse("2026-12-06T16:01:00Z"), ZoneOffset.UTC));

        job.prepareWeeklyPromoCode();

        verify(promoCodeService).createWeeklyRecapCode(LocalDate.of(2026, 12, 7));
    }

    @Test
    void sendsConfirmedUsersTheirWeeklyClaimAndPromoTotals() throws Exception {
        ClaimRepository claimRepository = mock(ClaimRepository.class);
        PromoCodeRedemptionRepository redemptionRepository = mock(PromoCodeRedemptionRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        PromoCodeService promoCodeService = mock(PromoCodeService.class);
        EmailService emailService = mock(EmailService.class);
        UserService userService = mock(UserService.class);

        User user = new User();
        user.setId(7L);
        user.setEmail("confirmed@example.com");
        user.setEnabled(true);
        when(userRepository.findAllByEnabledTrueOrderByIdAsc()).thenReturn(List.of(user));
        when(userService.getOrCreateReferralCode(7L)).thenReturn("REF123");

        ClaimRepository.WeeklyPointsTotal claimTotal = mock(ClaimRepository.WeeklyPointsTotal.class);
        when(claimTotal.getUserId()).thenReturn(7L);
        when(claimTotal.getPoints()).thenReturn(75.0);
        when(claimRepository.findWeeklyPointsForEnabledUsers(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(claimTotal));

        PromoCodeRedemptionRepository.WeeklyRedeemedPointsTotal promoTotal =
                mock(PromoCodeRedemptionRepository.WeeklyRedeemedPointsTotal.class);
        when(promoTotal.getUserId()).thenReturn(7L);
        when(promoTotal.getPoints()).thenReturn(100L);
        when(redemptionRepository.findWeeklyRedeemedPointsForEnabledUsers(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(promoTotal));

        PromoCode promoCode = new PromoCode();
        promoCode.setCode("SP-WEEKLY");
        promoCode.setExpiresAt(java.time.Instant.parse("2026-12-13T16:00:00Z"));
        when(promoCodeService.createWeeklyRecapCode(LocalDate.of(2026, 11, 30))).thenReturn(promoCode);

        WeeklyRecapEmailJob job = new WeeklyRecapEmailJob(
                claimRepository, redemptionRepository, userRepository, promoCodeService,
                emailService, userService, CLOCK);
        ReflectionTestUtils.setField(job, "publicBaseUrl", "https://www.spiriponzi.cloud/");

        job.sendWeeklyRecaps();

        LocalDateTime start = LocalDate.of(2026, 11, 30).atStartOfDay(ROME)
                .withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        LocalDateTime end = LocalDate.of(2026, 12, 6).atTime(LocalTime.of(17, 0)).atZone(ROME)
                .withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        InOrder weeklyRotation = inOrder(claimRepository, redemptionRepository, promoCodeService);
        weeklyRotation.verify(claimRepository).findWeeklyPointsForEnabledUsers(start, end);
        weeklyRotation.verify(redemptionRepository).findWeeklyRedeemedPointsForEnabledUsers(start, end);
        weeklyRotation.verify(promoCodeService).deleteExpiredWeeklyRecapCodes();
        weeklyRotation.verify(promoCodeService).createWeeklyRecapCode(LocalDate.of(2026, 11, 30));
        verify(emailService).sendWeeklyRecapEmail(
                "confirmed@example.com", "2026-11-30", "175", "SP-WEEKLY", "December 13, 2026 at 5:00 PM CET",
                "https://www.spiriponzi.cloud/promotions",
                "https://www.spiriponzi.cloud/affiliate/click/REF123");
    }
}
