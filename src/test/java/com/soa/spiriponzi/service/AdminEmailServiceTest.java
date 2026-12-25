package com.soa.spiriponzi.service;

import java.util.List;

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
    private final AdminEmailService adminEmailService = new AdminEmailService(userRepository, emailService);

    @Test
    void testEmailAlwaysTargetsConfiguredTestInbox() throws Exception {
        adminEmailService.sendTest("Subject", "Body");

        verify(emailService).sendAdminCampaignEmail(
                AdminEmailService.TEST_RECIPIENT, "Subject", "Body");
        verify(userRepository, never()).findAllById(org.mockito.ArgumentMatchers.anyIterable());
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
                adminEmailService.sendToUsers(List.of(1L, 2L, 1L), "Subject", "Body");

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
                () -> adminEmailService.sendToUsers(List.of(3L), "Subject", "Body"));
        verify(emailService, never()).sendAdminCampaignEmail(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void rejectsBlankOrHeaderInjectedSubjectsAndEmptyRecipients() {
        assertThrows(IllegalArgumentException.class,
                () -> adminEmailService.sendTest("Subject\nBcc: someone@example.com", "Body"));
        assertThrows(IllegalArgumentException.class,
                () -> adminEmailService.sendToUsers(List.of(), "Subject", "Body"));
    }

    @Test
    void exposesEmailDeliveryFailureForTheTestAction() throws Exception {
        org.mockito.Mockito.doThrow(new MessagingException("mail unavailable"))
                .when(emailService).sendAdminCampaignEmail(
                        AdminEmailService.TEST_RECIPIENT, "Subject", "Body");

        assertThrows(MessagingException.class, () -> adminEmailService.sendTest("Subject", "Body"));
    }
}
