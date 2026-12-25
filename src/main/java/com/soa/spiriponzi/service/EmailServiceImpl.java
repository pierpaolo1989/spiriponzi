package com.soa.spiriponzi.service;

import java.io.IOException;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import freemarker.template.Configuration;
import freemarker.template.TemplateException;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class EmailServiceImpl implements EmailService {

	private final Configuration configuration;
	private final JavaMailSender javaMailSender;

	@Value("${app.mail.from:info@spiriponzi.cloud}")
	private String fromAddress;

	@Value("${app.support.email:info@spiriponzi.cloud}")
	private String supportEmail;

	@Override
	public void sendPasswordResetEmail(String email, String resetUrl)
			throws MessagingException, IOException, TemplateException {
		MimeMessage mimeMessage = javaMailSender.createMimeMessage();
		MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, "UTF-8");
		helper.setFrom(fromAddress);
		helper.setSubject("Reset your Spiriponzi password");
		helper.setTo(email);
		String emailContent = getEmailContent(resetUrl);
		helper.setText(emailContent, true);
		javaMailSender.send(mimeMessage);
	}

	@Override
	public void sendActivationEmail(String email, String activationUrl)
			throws MessagingException, IOException, TemplateException {
		MimeMessage mimeMessage = javaMailSender.createMimeMessage();
		MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, "UTF-8");
		helper.setFrom(fromAddress);
		helper.setSubject("Activate your Spiriponzi account");
		helper.setTo(email);
		StringWriter stringWriter = new StringWriter();
		Map<String, Object> model = new HashMap<>();
		model.put("activationUrl", activationUrl);
		configuration.getTemplate("activation-email.ftlh").process(model, stringWriter);
		helper.setText(stringWriter.toString(), true);
		javaMailSender.send(mimeMessage);
	}

	@Override
	public void sendAdminLoginCode(String email, String verificationCode) throws MessagingException {
		MimeMessage mimeMessage = javaMailSender.createMimeMessage();
		MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
		helper.setFrom(fromAddress);
		helper.setSubject("Spiriponzi admin sign-in verification code");
		helper.setTo(email);
		String textContent = "Your Spiriponzi admin verification code is:\n\n"
				+ verificationCode
				+ "\n\nIt expires in 5 minutes. Long-press the code to copy it. "
				+ "If you did not try to sign in, you can ignore this email.";
		String htmlContent = """
				<!doctype html>
				<html lang="en">
				<body style="margin:0;padding:24px;font-family:Arial,sans-serif;color:#333;">
					<p>Your Spiriponzi admin verification code is:</p>
					<p style="margin:24px 0;text-align:center;">
						<strong style="display:inline-block;padding:12px 20px;border:1px solid #dfe5fa;border-radius:8px;background:#f8f9fc;color:#243b73;font-family:monospace;font-size:32px;letter-spacing:0.3em;-webkit-user-select:all;user-select:all;">%s</strong>
					</p>
					<p>Long-press the code to copy it. It expires in 5 minutes.</p>
					<p>If you did not try to sign in, you can ignore this email.</p>
				</body>
				</html>
				""".formatted(verificationCode);
		helper.setText(textContent, htmlContent);
		javaMailSender.send(mimeMessage);
	}

	@Override
	public void sendAdminCampaignEmail(String email, String subject, String body) throws MessagingException {
		MimeMessage mimeMessage = javaMailSender.createMimeMessage();
		MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, "UTF-8");
		helper.setFrom(fromAddress);
		helper.setTo(email);
		helper.setSubject(subject);
		helper.setText(body, false);
		javaMailSender.send(mimeMessage);
	}

	@Override
	public void sendWeeklyRecapEmail(
			String email,
			String weekStartingOn,
			String pointsEarned,
			String promoCode,
			String promoCodeExpiresAt,
			String promotionsUrl,
			String referralUrl) throws MessagingException {
		MimeMessage mimeMessage = javaMailSender.createMimeMessage();
		MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
		helper.setFrom(fromAddress);
		helper.setTo(email);
		helper.setSubject("Your Spiriponzi weekly recap + 100 coins");

		String plainText = """
				Hello!

				Here is your Spiriponzi weekly recap for the week starting %s.
				You earned %s coins this week.

				Your 100-coin promo code: %s
				Redeem it at %s. It is valid until %s (Rome time) and can be redeemed once per account.

				Invite friends to join Spiriponzi and help grow the community:
				%s
				""".formatted(weekStartingOn, pointsEarned, promoCode, promotionsUrl, promoCodeExpiresAt, referralUrl);
		String htmlContent = """
				<!doctype html>
				<html lang="en">
				<body style="margin:0;padding:24px;font-family:Arial,sans-serif;color:#333;">
					<h1 style="font-size:22px;">Your Spiriponzi weekly recap</h1>
					<p>Here is your recap for the week starting <strong>%s</strong>.</p>
					<p>You earned <strong>%s coins</strong> this week.</p>
					<p>Your 100-coin promo code:</p>
					<p style="margin:20px 0;text-align:center;">
						<strong style="display:inline-block;padding:12px 20px;border:1px solid #dfe5fa;border-radius:8px;background:#f8f9fc;color:#243b73;font-family:monospace;font-size:24px;letter-spacing:0.1em;">%s</strong>
					</p>
					<p><a href="%s">Redeem your code</a>. It is valid until %s (Rome time) and can be redeemed once per account.</p>
					<p>Invite friends to join Spiriponzi and help grow the community:</p>
					<p><a href="%s">%s</a></p>
				</body>
				</html>
				""".formatted(
				HtmlUtils.htmlEscape(weekStartingOn),
				HtmlUtils.htmlEscape(pointsEarned),
				HtmlUtils.htmlEscape(promoCode),
				HtmlUtils.htmlEscape(promotionsUrl),
				HtmlUtils.htmlEscape(promoCodeExpiresAt),
				HtmlUtils.htmlEscape(referralUrl),
				HtmlUtils.htmlEscape(referralUrl));
		helper.setText(plainText, htmlContent);
		javaMailSender.send(mimeMessage);
	}

	@Override
	public void sendSupportTicket(String requesterEmail, String topic, String message) throws MessagingException {
		MimeMessage mimeMessage = javaMailSender.createMimeMessage();
		MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, "UTF-8");
		helper.setFrom(fromAddress);
		helper.setTo(supportEmail);
		helper.setReplyTo(requesterEmail);
		helper.setSubject("Spiriponzi support request: " + topic);
		helper.setText("From: " + requesterEmail + "\nTopic: " + topic + "\n\n" + message, false);
		javaMailSender.send(mimeMessage);
	}

	String getEmailContent(String resetUrl) throws IOException, TemplateException {
		StringWriter stringWriter = new StringWriter();
		Map<String, Object> model = new HashMap<>();
		model.put("resetUrl", resetUrl);
		configuration.getTemplate("email.ftlh").process(model, stringWriter);
		return stringWriter.getBuffer().toString();
	}
}
