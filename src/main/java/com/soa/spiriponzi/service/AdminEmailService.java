package com.soa.spiriponzi.service;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;

import com.soa.spiriponzi.model.User;
import com.soa.spiriponzi.repository.UserRepository;

import jakarta.mail.MessagingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class AdminEmailService {
    public static final String TEST_RECIPIENT = "pierpaolo.ppdd@gmail.com";
    private static final int MAX_SUBJECT_LENGTH = 200;
    private static final int MAX_BODY_LENGTH = 20_000;

    private final UserRepository userRepository;
    private final EmailService emailService;

    public List<User> enabledRecipients() {
        return userRepository.findAllByEnabledTrueOrderByIdAsc();
    }

    public void sendTest(String subject, String body) throws MessagingException {
        validateMessage(subject, body);
        try {
            emailService.sendAdminCampaignEmail(TEST_RECIPIENT, subject.trim(), body);
        } catch (MessagingException | MailException exception) {
            log.error("Could not send admin campaign test email", exception);
            throw exception;
        }
    }

    public SendResult sendToUsers(List<Long> recipientIds, String subject, String body) {
        validateMessage(subject, body);
        if (recipientIds == null || recipientIds.isEmpty()) {
            throw new IllegalArgumentException("Seleziona almeno un destinatario.");
        }

        Set<Long> uniqueIds = new LinkedHashSet<>(recipientIds);
        Map<Long, User> usersById = new LinkedHashMap<>();
        for (User user : userRepository.findAllById(uniqueIds)) {
            usersById.put(user.getId(), user);
        }
        if (usersById.size() != uniqueIds.size()
                || uniqueIds.stream().anyMatch(id -> !usersById.containsKey(id) || !usersById.get(id).isEnabled())) {
            throw new IllegalArgumentException("Uno o più destinatari non sono iscritti o attivi.");
        }

        int sent = 0;
        int failed = 0;
        for (Long id : uniqueIds) {
            User user = usersById.get(id);
            try {
                emailService.sendAdminCampaignEmail(user.getEmail(), subject.trim(), body);
                sent++;
            } catch (MessagingException | MailException exception) {
                failed++;
                log.error("Could not send admin campaign email to user id {}", id, exception);
            }
        }
        return new SendResult(sent, failed);
    }

    private void validateMessage(String subject, String body) {
        if (subject == null || subject.isBlank() || subject.length() > MAX_SUBJECT_LENGTH
                || subject.indexOf('\r') >= 0 || subject.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("L'oggetto è obbligatorio e deve contenere al massimo 200 caratteri.");
        }
        if (body == null || body.isBlank() || body.length() > MAX_BODY_LENGTH) {
            throw new IllegalArgumentException("Il testo è obbligatorio e deve contenere al massimo 20.000 caratteri.");
        }
    }

    public record SendResult(int sent, int failed) {}
}
