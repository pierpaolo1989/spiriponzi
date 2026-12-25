package com.soa.spiriponzi.service;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
    private static final Set<String> TEMPLATES = Set.of("weekly", "trustpilot", "updates");
    private static final Pattern WEEKLY_TOKEN = Pattern.compile("\\{\\{([a-zA-Z]+)}}");

    private final UserRepository userRepository;
    private final EmailService emailService;
    private final WeeklyRecapCampaignService recapCampaignService;

    public List<User> enabledRecipients() {
        return userRepository.findAllByEnabledTrueOrderByIdAsc();
    }

    public void sendTest(String template, String subject, String body) throws MessagingException {
        validateMessage(template, subject, body);
        if ("weekly".equals(template)) {
            WeeklyRecapCampaignService.Campaign campaign = recapCampaignService.prepareCurrentWeek();
            WeeklyRecapCampaignService.RecapValues values = recapCampaignService.forTest(campaign);
            subject = resolveWeeklyTokens(subject, values.asTemplateValues());
            body = resolveWeeklyTokens(body, values.asTemplateValues());
        }
        try {
            emailService.sendAdminCampaignEmail(TEST_RECIPIENT, subject.trim(), body);
        } catch (MessagingException | MailException exception) {
            log.error("Could not send admin campaign test email", exception);
            throw exception;
        }
    }

    public SendResult sendToUsers(List<Long> recipientIds, String template, String subject, String body) {
        validateMessage(template, subject, body);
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

        WeeklyRecapCampaignService.Campaign recap = "weekly".equals(template)
                ? recapCampaignService.prepareCurrentWeek() : null;
        int sent = 0;
        int failed = 0;
        for (Long id : uniqueIds) {
            User user = usersById.get(id);
            String resolvedSubject = subject.trim();
            String resolvedBody = body;
            if (recap != null) {
                Map<String, String> values = recapCampaignService.forUser(user, recap).asTemplateValues();
                resolvedSubject = resolveWeeklyTokens(resolvedSubject, values);
                resolvedBody = resolveWeeklyTokens(resolvedBody, values);
            }
            try {
                emailService.sendAdminCampaignEmail(user.getEmail(), resolvedSubject, resolvedBody);
                sent++;
            } catch (MessagingException | MailException exception) {
                failed++;
                log.error("Could not send admin campaign email to user id {}", id, exception);
            }
        }
        return new SendResult(sent, failed);
    }

    private void validateMessage(String template, String subject, String body) {
        if (!TEMPLATES.contains(template)) {
            throw new IllegalArgumentException("Seleziona un template email valido.");
        }
        if (subject == null || subject.isBlank() || subject.length() > MAX_SUBJECT_LENGTH
                || subject.indexOf('\r') >= 0 || subject.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("L'oggetto è obbligatorio e deve contenere al massimo 200 caratteri.");
        }
        if (body == null || body.isBlank() || body.length() > MAX_BODY_LENGTH) {
            throw new IllegalArgumentException("Il testo è obbligatorio e deve contenere al massimo 20.000 caratteri.");
        }
    }

    private String resolveWeeklyTokens(String content, Map<String, String> values) {
        Matcher matcher = WEEKLY_TOKEN.matcher(content);
        StringBuffer resolved = new StringBuffer();
        while (matcher.find()) {
            String value = values.get(matcher.group(1));
            if (value != null) {
                matcher.appendReplacement(resolved, Matcher.quoteReplacement(value));
            }
        }
        matcher.appendTail(resolved);
        return resolved.toString();
    }

    public record SendResult(int sent, int failed) {}
}
