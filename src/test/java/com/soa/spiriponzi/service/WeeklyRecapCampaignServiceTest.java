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
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WeeklyRecapCampaignServiceTest {
    private static final ZoneId ROME = ZoneId.of("Europe/Rome");
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-12-12T12:00:00Z"), ZoneOffset.UTC);

    @Test
    void preparesCurrentWeekSummaryAndBuildsPersonalizedRecipientValues() {
        ClaimRepository claims = mock(ClaimRepository.class);
        PromoCodeRedemptionRepository redemptions = mock(PromoCodeRedemptionRepository.class);
        PromoCodeService promoCodes = mock(PromoCodeService.class);
        UserService userService = mock(UserService.class);

        ClaimRepository.WeeklyPointsTotal claimTotal = mock(ClaimRepository.WeeklyPointsTotal.class);
        when(claimTotal.getUserId()).thenReturn(7L);
        when(claimTotal.getPoints()).thenReturn(75.0);
        when(claims.findWeeklyPointsForEnabledUsers(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(claimTotal));
        PromoCodeRedemptionRepository.WeeklyRedeemedPointsTotal redemptionTotal =
                mock(PromoCodeRedemptionRepository.WeeklyRedeemedPointsTotal.class);
        when(redemptionTotal.getUserId()).thenReturn(7L);
        when(redemptionTotal.getPoints()).thenReturn(100L);
        when(redemptions.findWeeklyRedeemedPointsForEnabledUsers(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(redemptionTotal));

        PromoCode promoCode = new PromoCode();
        promoCode.setCode("SP-WEEKLY");
        promoCode.setExpiresAt(Instant.parse("2026-12-20T16:00:00Z"));
        when(promoCodes.createWeeklyRecapCode(LocalDate.of(2026, 12, 7))).thenReturn(promoCode);
        when(userService.getOrCreateReferralCode(7L)).thenReturn("REF123");

        WeeklyRecapCampaignService service = new WeeklyRecapCampaignService(
                claims, redemptions, promoCodes, userService, CLOCK);
        ReflectionTestUtils.setField(service, "publicBaseUrl", "https://www.spiriponzi.cloud/");

        WeeklyRecapCampaignService.Campaign campaign = service.prepareCurrentWeek();
        WeeklyRecapCampaignService.RecapValues values =
                service.forUser(User.builder().id(7L).email("user@example.com").build(), campaign);

        LocalDateTime start = LocalDate.of(2026, 12, 7).atStartOfDay(ROME)
                .withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        LocalDateTime end = LocalDate.of(2026, 12, 13).atTime(LocalTime.of(17, 0)).atZone(ROME)
                .withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        verify(claims).findWeeklyPointsForEnabledUsers(start, end);
        verify(redemptions).findWeeklyRedeemedPointsForEnabledUsers(start, end);
        verify(promoCodes).deleteExpiredWeeklyRecapCodes();
        assertEquals(LocalDate.of(2026, 12, 7), campaign.weekStartingOn());
        assertEquals("175", values.pointsEarned());
        assertEquals("SP-WEEKLY", values.promoCode());
        assertEquals("December 20, 2026 at 5:00 PM CET", values.promoCodeExpiresAt());
        assertEquals("https://www.spiriponzi.cloud/promotions", values.promotionsUrl());
        assertEquals("https://www.spiriponzi.cloud/affiliate/click/REF123", values.referralUrl());
    }
}
