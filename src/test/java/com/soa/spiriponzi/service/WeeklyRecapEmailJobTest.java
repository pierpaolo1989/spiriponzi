package com.soa.spiriponzi.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import com.soa.spiriponzi.model.PromoCode;
import com.soa.spiriponzi.model.User;
import com.soa.spiriponzi.repository.UserRepository;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WeeklyRecapEmailJobTest {
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-12-06T15:00:00Z"), ZoneOffset.UTC);

    @Test
    void preparesThisWeeksPromoCodeWhenApplicationStarts() {
        PromoCodeService promoCodeService = mock(PromoCodeService.class);
        EmailService emailService = mock(EmailService.class);
        WeeklyRecapEmailJob job = new WeeklyRecapEmailJob(
                mock(UserRepository.class),
                promoCodeService,
                emailService,
                mock(WeeklyRecapCampaignService.class),
                CLOCK);

        job.prepareWeeklyPromoCode();

        verify(promoCodeService).createWeeklyRecapCode(LocalDate.of(2026, 11, 30));
        verifyNoInteractions(emailService);
    }

    @Test
    void preparesNextWeeksCodeIfApplicationStartsAfterTheScheduledEmail() {
        PromoCodeService promoCodeService = mock(PromoCodeService.class);
        WeeklyRecapEmailJob job = new WeeklyRecapEmailJob(
                mock(UserRepository.class),
                promoCodeService,
                mock(EmailService.class),
                mock(WeeklyRecapCampaignService.class),
                Clock.fixed(Instant.parse("2026-12-06T16:01:00Z"), ZoneOffset.UTC));

        job.prepareWeeklyPromoCode();

        verify(promoCodeService).createWeeklyRecapCode(LocalDate.of(2026, 12, 7));
    }

    @Test
    void sendsConfirmedUsersTheirWeeklyClaimAndPromoTotals() throws Exception {
        UserRepository userRepository = mock(UserRepository.class);
        PromoCodeService promoCodeService = mock(PromoCodeService.class);
        EmailService emailService = mock(EmailService.class);
        WeeklyRecapCampaignService recapCampaignService = mock(WeeklyRecapCampaignService.class);

        User user = new User();
        user.setId(7L);
        user.setEmail("confirmed@example.com");
        user.setEnabled(true);
        when(userRepository.findAllByEnabledTrueOrderByIdAsc()).thenReturn(List.of(user));
        WeeklyRecapCampaignService.Campaign campaign = new WeeklyRecapCampaignService.Campaign(
                LocalDate.of(2026, 11, 30), Map.of(7L, 175.0), "SP-WEEKLY",
                "December 13, 2026 at 5:00 PM CET", "https://www.spiriponzi.cloud/promotions",
                "https://www.spiriponzi.cloud");
        WeeklyRecapCampaignService.RecapValues values = new WeeklyRecapCampaignService.RecapValues(
                "2026-11-30", "175", "SP-WEEKLY", "December 13, 2026 at 5:00 PM CET",
                "https://www.spiriponzi.cloud/promotions",
                "https://www.spiriponzi.cloud/affiliate/click/REF123");
        when(recapCampaignService.prepareCurrentWeek()).thenReturn(campaign);
        when(recapCampaignService.forUser(user, campaign)).thenReturn(values);

        WeeklyRecapEmailJob job = new WeeklyRecapEmailJob(
                userRepository, promoCodeService, emailService, recapCampaignService, CLOCK);

        job.sendWeeklyRecaps();

        verify(recapCampaignService).prepareCurrentWeek();
        verify(recapCampaignService).forUser(user, campaign);
        verify(emailService).sendWeeklyRecapEmail(
                "confirmed@example.com", "2026-11-30", "175", "SP-WEEKLY", "December 13, 2026 at 5:00 PM CET",
                "https://www.spiriponzi.cloud/promotions",
                "https://www.spiriponzi.cloud/affiliate/click/REF123");
    }
}
