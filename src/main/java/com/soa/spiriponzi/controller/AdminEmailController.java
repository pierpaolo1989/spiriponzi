package com.soa.spiriponzi.controller;

import java.util.List;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.mail.MailException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.soa.spiriponzi.service.AdminEmailService;

import jakarta.mail.MessagingException;
import lombok.RequiredArgsConstructor;

@Controller
@RequiredArgsConstructor
public class AdminEmailController {
    private final AdminEmailService adminEmailService;

    @GetMapping("/admin/emails")
    public String emails(Model model) {
        model.addAttribute("recipients", adminEmailService.enabledRecipients());
        model.addAttribute("testRecipient", AdminEmailService.TEST_RECIPIENT);
        return "admin/emails";
    }

    @PostMapping("/admin/emails/test")
    public String sendTest(
            @RequestParam String template,
            @RequestParam String subject,
            @RequestParam String body,
            RedirectAttributes flash) {
        try {
            adminEmailService.sendTest(template, subject, body);
            flash.addFlashAttribute("message",
                    "Email di prova inviata a " + AdminEmailService.TEST_RECIPIENT + ".");
        } catch (IllegalArgumentException exception) {
            flash.addFlashAttribute("error", exception.getMessage());
        } catch (MessagingException | MailException exception) {
            flash.addFlashAttribute("error",
                    "Invio dell'email di prova non riuscito. Verifica la configurazione email e riprova.");
        }
        return "redirect:/admin/emails";
    }

    @PostMapping("/admin/emails/send")
    public String sendToUsers(
            @RequestParam(required = false) List<Long> recipientIds,
            @RequestParam String template,
            @RequestParam String subject,
            @RequestParam String body,
            RedirectAttributes flash) {
        try {
            AdminEmailService.SendResult result =
                    adminEmailService.sendToUsers(recipientIds, template, subject, body);
            String message = "Email inviate: " + result.sent() + ".";
            if (result.failed() > 0) {
                message += " Invii non riusciti: " + result.failed() + ".";
            }
            flash.addFlashAttribute(result.failed() == 0 ? "message" : "error", message);
        } catch (IllegalArgumentException exception) {
            flash.addFlashAttribute("error", exception.getMessage());
        }
        return "redirect:/admin/emails";
    }
}
