package com.soa.spiriponzi.service;

import java.util.List;
import java.util.Map;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;

import com.soa.spiriponzi.model.User;
import com.soa.spiriponzi.repository.UserRepository;

import jakarta.mail.MessagingException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminEmailServiceTest {
    private final UserRepository userRepository = mock(UserRepository.class);
    private final EmailService emailService = mock(EmailService.class);
    private final WeeklyRecapCampaignService recapCampaignService = mock(WeeklyRecapCampaignService.class);
    private final AdminEmailService adminEmailService =
            new AdminEmailService(userRepository, emailService, recapCampaignService);

    @Test
    void testEmailAlwaysTargetsConfiguredTestInbox() throws Exception {
        adminEmailService.sendTest("updates", "Subject", "Body");

        verify(emailService).sendAdminCampaignEmail(
                AdminEmailService.TEST_RECIPIENT, "Subject", "Body");
        verify(userRepository, never()).findAllById(org.mockito.ArgumentMatchers.anyIterable());
    }

    @Test
    void weeklyTestEmailGetsSafeSampleValuesForPersonalizedFields() throws Exception {
        WeeklyRecapCampaignService.Campaign campaign = campaign();
        when(recapCampaignService.prepareCurrentWeek()).thenReturn(campaign);
        when(recapCampaignService.forTest(campaign)).thenReturn(values("0", "TEST-CODE"));

        adminEmailService.sendTest(
                "weekly", "Your {{pointsEarned}} coins", "Code: {{promoCode}}");

        verify(emailService).sendAdminCampaignEmail(
                AdminEmailService.TEST_RECIPIENT, "Your 0 coins", "Code: TEST-CODE");
    }

    @Test
    void sendsIndividuallyToSelectedUsersAndContinuesAfterDeliveryFailure() throws Exception {
        User first = User.builder().id(1L).email("first@example.com").enabled(true).build();
        User second = User.builder().id(2L).email("second@example.com").enabled(true).build();
        when(userRepository.findAllById(org.mockito.ArgumentMatchers.<Long>anyIterable()))
                .thenReturn(List.of(first, second));
        org.mockito.Mockito.doThrow(new MailSendException("mail unavailable"))
                .when(emailService).sendAdminCampaignEmail("second@example.com", "Subject", "Body");

        AdminEmailService.SendResult result =
                adminEmailService.sendToUsers(List.of(1L, 2L, 1L), "updates", "Subject", "Body");

        assertEquals(1, result.sent());
        assertEquals(1, result.failed());
        verify(emailService).sendAdminCampaignEmail("first@example.com", "Subject", "Body");
    }

    @Test
    void refusesDisabledOrUnknownRecipientsBeforeSending() throws Exception {
        User disabled = User.builder().id(3L).email("disabled@example.com").enabled(false).build();
        when(userRepository.findAllById(org.mockito.ArgumentMatchers.<Long>anyIterable()))
                .thenReturn(List.of(disabled));

        assertThrows(IllegalArgumentException.class,
                () -> adminEmailService.sendToUsers(List.of(3L), "updates", "Subject", "Body"));
        verify(emailService, never()).sendAdminCampaignEmail(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void rejectsBlankOrHeaderInjectedSubjectsAndEmptyRecipients() {
        assertThrows(IllegalArgumentException.class,
                () -> adminEmailService.sendTest("updates", "Subject\nBcc: someone@example.com", "Body"));
        assertThrows(IllegalArgumentException.class,
                () -> adminEmailService.sendToUsers(List.of(), "updates", "Subject", "Body"));
    }

    @Test
    void exposesEmailDeliveryFailureForTheTestAction() throws Exception {
        org.mockito.Mockito.doThrow(new MessagingException("mail unavailable"))
                .when(emailService).sendAdminCampaignEmail(
                        AdminEmailService.TEST_RECIPIENT, "Subject", "Body");

        assertThrows(MessagingException.class,
                () -> adminEmailService.sendTest("updates", "Subject", "Body"));
    }

    @Test
    void weeklyCampaignPersonalizesTheBodyForEachSelectedAccount() throws Exception {
        User user = User.builder().id(7L).email("user@example.com").enabled(true).build();
        when(userRepository.findAllById(org.mockito.ArgumentMatchers.<Long>anyIterable()))
                .thenReturn(List.of(user));
        WeeklyRecapCampaignService.Campaign campaign = campaign();
        when(recapCampaignService.prepareCurrentWeek()).thenReturn(campaign);
        when(recapCampaignService.forUser(user, campaign)).thenReturn(values("175", "SP-WEEKLY"));

        AdminEmailService.SendResult result = adminEmailService.sendToUsers(
                List.of(7L), "weekly", "Recap {{weekStartingOn}}",
                "You earned {{pointsEarned}} coins. Code {{promoCode}} expires {{promoCodeExpiresAt}}."
                        + " Redeem {{promotionsUrl}} and invite friends {{referralUrl}}.");

        assertEquals(1, result.sent());
        verify(emailService).sendAdminCampaignEmail(
                "user@example.com", "Recap 2026-12-07",
                "You earned 175 coins. Code SP-WEEKLY expires December 20, 2026 at 5:00 PM CET."
                        + " Redeem https://www.spiriponzi.cloud/promotions and invite friends "
                        + "https://www.spiriponzi.cloud/affiliate/click/REF123.");
    }

    private WeeklyRecapCampaignService.Campaign campaign() {
        return new WeeklyRecapCampaignService.Campaign(LocalDate.of(2026, 12, 7), Map.of(),
                "SP-WEEKLY", "December 20, 2026 at 5:00 PM CET",
                "https://www.spiriponzi.cloud/promotions", "https://www.spiriponzi.cloud");
    }

    private WeeklyRecapCampaignService.RecapValues values(String points, String promoCode) {
        return new WeeklyRecapCampaignService.RecapValues(
                "2026-12-07", points, promoCode, "December 20, 2026 at 5:00 PM CET",
                "https://www.spiriponzi.cloud/promotions",
                "https://www.spiriponzi.cloud/affiliate/click/REF123");
    }
}
