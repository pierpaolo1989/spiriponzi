package com.soa.spiriponzi.service;

import java.util.Properties;

import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import freemarker.template.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailServiceImplTest {

    @Test
    void adminLoginCodeIsIsolatedAndEasyToCopyInBothEmailFormats() throws Exception {
        Configuration configuration = mock(Configuration.class);
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);
        EmailServiceImpl emailService = new EmailServiceImpl(configuration, mailSender);
        ReflectionTestUtils.setField(emailService, "fromAddress", "info@spiriponzi.cloud");

        emailService.sendAdminLoginCode("admin@example.com", "012345");

        verify(mailSender).send(message);
        message.saveChanges();
        assertEquals("admin@example.com", message.getAllRecipients()[0].toString());
        assertEquals("Spiriponzi admin sign-in verification code", message.getSubject());
        String plainText = findTextPart(message, "text/plain");
        assertTrue(plainText.lines().anyMatch("012345"::equals), plainText);
        assertTrue(findTextPart(message, "text/html").contains(">012345</strong>"));
    }

    @Test
    void weeklyRecapEmailIncludesPointsPromoExpiryAndReferralLinkInEnglish() throws Exception {
        Configuration configuration = mock(Configuration.class);
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);
        EmailServiceImpl emailService = new EmailServiceImpl(configuration, mailSender);
        ReflectionTestUtils.setField(emailService, "fromAddress", "info@spiriponzi.cloud");

        emailService.sendWeeklyRecapEmail(
                "user@example.com", "2026-11-30", "175", "SP-TEST",
                "December 13, 2026 at 5:00 PM CET",
                "https://www.spiriponzi.cloud/promotions",
                "https://www.spiriponzi.cloud/affiliate/click/REF123");

        verify(mailSender).send(message);
        message.saveChanges();
        assertEquals("user@example.com", message.getAllRecipients()[0].toString());
        assertEquals("Your Spiriponzi weekly recap + 100 coins", message.getSubject());
        String plainText = findTextPart(message, "text/plain");
        assertTrue(plainText.contains("175 coins"), plainText);
        assertTrue(plainText.contains("SP-TEST"), plainText);
        assertTrue(plainText.contains("December 13, 2026 at 5:00 PM CET"), plainText);
        assertTrue(plainText.contains("affiliate/click/REF123"), plainText);
        String html = findTextPart(message, "text/html");
        assertTrue(html.contains("lang=\"en\""), html);
        assertTrue(html.contains("Points earned this week"), html);
        assertTrue(html.contains("background:#f2f4fa"), html);
        assertTrue(html.contains("December 13, 2026 at 5:00 PM CET"), html);
        assertTrue(html.contains("affiliate/click/REF123"), html);
    }

    @Test
    void supportTicketIsSentToSupportWithRequesterAsReplyTo() throws Exception {
        Configuration configuration = mock(Configuration.class);
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);
        EmailServiceImpl emailService = new EmailServiceImpl(configuration, mailSender);
        ReflectionTestUtils.setField(emailService, "fromAddress", "info@spiriponzi.cloud");
        ReflectionTestUtils.setField(emailService, "supportEmail", "support@example.com");

        emailService.sendSupportTicket(
                "player@example.com", "Missing credit", "Survey reward is missing.");

        verify(mailSender).send(message);
        assertEquals("support@example.com", message.getAllRecipients()[0].toString());
        assertEquals("player@example.com", message.getReplyTo()[0].toString());
        assertEquals("Spiriponzi support request: Missing credit", message.getSubject());
        assertTrue(message.getContent().toString().contains("Survey reward is missing."));
    }

    @Test
    void adminCampaignEmailSendsEditableContentAsStyledHtmlAndPlainText() throws Exception {
        Configuration configuration = mock(Configuration.class);
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);
        EmailServiceImpl emailService = new EmailServiceImpl(configuration, mailSender);
        ReflectionTestUtils.setField(emailService, "fromAddress", "info@spiriponzi.cloud");

        String body = "First line\n\nSecond line\nhttps://it.trustpilot.com/review/spiriponzi.cloud\n<script>bad</script>";
        emailService.sendAdminCampaignEmail("recipient@example.com", "Campaign subject", body);

        verify(mailSender).send(message);
        message.saveChanges();
        assertEquals("recipient@example.com", message.getAllRecipients()[0].toString());
        assertEquals("Campaign subject", message.getSubject());
        assertTrue(message.isMimeType("multipart/mixed"));
        assertEquals(body, findTextPart(message, "text/plain"));
        String html = findTextPart(message, "text/html");
        assertTrue(html.contains("background:#f2f4fa"), html);
        assertTrue(html.contains("Campaign subject"), html);
        assertTrue(html.contains("<a href=\"https://it.trustpilot.com/review/spiriponzi.cloud\""), html);
        assertTrue(html.contains("&lt;script&gt;bad&lt;/script&gt;"), html);
        assertFalse(html.contains("<script>bad</script>"), html);
    }

    private String findTextPart(Part part, String mimeType) throws Exception {
        Object content = part.getContent();
        if (content instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart bodyPart = multipart.getBodyPart(i);
                String text = findTextPart(bodyPart, mimeType);
                if (text != null) {
                    return text;
                }
            }
        }
        if (part.isMimeType(mimeType) && content instanceof String text) {
            return text;
        }
        return null;
    }
}
