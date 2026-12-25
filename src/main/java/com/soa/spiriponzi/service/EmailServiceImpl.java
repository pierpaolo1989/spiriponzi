package com.soa.spiriponzi.service;

import java.io.IOException;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
	private static final Pattern WEB_LINK = Pattern.compile("https?://[^\\s<>\"']+");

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
		MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
		helper.setFrom(fromAddress);
		helper.setTo(email);
		helper.setSubject(subject);
		helper.setText(body, campaignHtml(subject, body));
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
				<body style="margin:0;padding:0;background:#f2f4fa;font-family:Arial,sans-serif;color:#26324b;">
					<table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="background:#f2f4fa;">
						<tr><td align="center" style="padding:32px 12px;">
							<table role="presentation" width="600" cellspacing="0" cellpadding="0"
								style="width:100%%;max-width:600px;background:#fff;border:1px solid #e5e9f2;border-radius:14px;overflow:hidden;">
								<tr><td style="padding:24px 32px;background:#243b73;color:#fff;">
									<div style="font-size:12px;letter-spacing:2px;font-weight:bold;color:#cdd8ff;">SPIRIPONZI</div>
									<div style="font-size:14px;margin-top:6px;color:#e8edff;">Your weekly progress, rewards and referrals</div>
								</td></tr>
								<tr><td style="padding:32px;">
									<h1 style="margin:0 0 20px;font-size:24px;line-height:1.3;color:#243b73;">Your Spiriponzi weekly recap</h1>
									<p style="margin:0 0 16px;line-height:1.65;">Here is your recap for the week starting <strong>%s</strong>.</p>
									<table role="presentation" width="100%%" cellspacing="0" cellpadding="0"
										style="margin:20px 0;background:#f5f7ff;border:1px solid #e2e8ff;border-radius:10px;">
										<tr><td style="padding:18px 20px;">
											<div style="font-size:13px;color:#66718a;">Points earned this week</div>
											<div style="font-size:26px;font-weight:bold;color:#243b73;margin-top:4px;">%s coins</div>
										</td></tr>
									</table>
									<p style="margin:24px 0 10px;line-height:1.6;">Your <strong>100-coin promo code</strong>:</p>
									<table role="presentation" align="center" cellspacing="0" cellpadding="0"
										style="margin:0 auto 22px;background:#f8f9fc;border:1px solid #dfe5fa;border-radius:9px;">
										<tr><td style="padding:13px 20px;font-family:monospace;font-size:22px;font-weight:bold;letter-spacing:2px;color:#243b73;">%s</td></tr>
									</table>
									<p style="margin:0 0 24px;line-height:1.65;">
										<a href="%s" style="display:inline-block;padding:11px 18px;border-radius:7px;background:#4e73df;color:#fff;text-decoration:none;font-weight:bold;">Redeem your code</a>
										<br><span style="font-size:13px;color:#66718a;">Valid until %s (Rome time), once per account.</span>
									</p>
									<hr style="border:0;border-top:1px solid #e8ebf2;margin:24px 0;">
									<p style="margin:0 0 8px;line-height:1.6;">Invite friends to join Spiriponzi and help grow the community:</p>
									<p style="margin:0;line-height:1.6;"><a href="%s" style="color:#3557b7;word-break:break-all;">%s</a></p>
								</td></tr>
								<tr><td style="padding:18px 32px;background:#f8f9fc;border-top:1px solid #e8ebf2;color:#75809a;font-size:12px;">
									Thanks for being part of the Spiriponzi community.
								</td></tr>
							</table>
						</td></tr>
					</table>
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

	private String campaignHtml(String subject, String body) {
		String safeBody = HtmlUtils.htmlEscape(body).replace("\r\n", "\n").replace('\r', '\n');
		Matcher linkMatcher = WEB_LINK.matcher(safeBody);
		StringBuffer linkedBody = new StringBuffer();
		while (linkMatcher.find()) {
			String url = linkMatcher.group();
			String link = "<a href=\"" + url
					+ "\" style=\"color:#3557b7;text-decoration:underline;word-break:break-all;\">" + url + "</a>";
			linkMatcher.appendReplacement(linkedBody, Matcher.quoteReplacement(link));
		}
		linkMatcher.appendTail(linkedBody);

		String paragraphs = Arrays.stream(linkedBody.toString().split("\\n{2,}"))
				.map(paragraph -> "<p style=\"margin:0 0 18px;line-height:1.7;\">"
						+ paragraph.replace("\n", "<br>\n") + "</p>")
				.collect(java.util.stream.Collectors.joining());
		return """
				<!doctype html>
				<html lang="en">
				<body style="margin:0;padding:0;background:#f2f4fa;font-family:Arial,sans-serif;color:#26324b;">
					<table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="background:#f2f4fa;">
						<tr><td align="center" style="padding:32px 12px;">
							<table role="presentation" width="600" cellspacing="0" cellpadding="0"
								style="width:100%%;max-width:600px;background:#fff;border:1px solid #e5e9f2;border-radius:14px;overflow:hidden;">
								<tr><td style="padding:24px 32px;background:#243b73;color:#fff;">
									<div style="font-size:12px;letter-spacing:2px;font-weight:bold;color:#cdd8ff;">SPIRIPONZI</div>
									<div style="font-size:14px;margin-top:6px;color:#e8edff;">A message for our community</div>
								</td></tr>
								<tr><td style="padding:32px;">
									<h1 style="margin:0 0 22px;font-size:24px;line-height:1.35;color:#243b73;">%s</h1>
									%s
								</td></tr>
								<tr><td style="padding:18px 32px;background:#f8f9fc;border-top:1px solid #e8ebf2;color:#75809a;font-size:12px;line-height:1.6;">
									Thanks for being part of the Spiriponzi community.<br>
									<a href="https://www.spiriponzi.cloud" style="color:#3557b7;">www.spiriponzi.cloud</a>
								</td></tr>
							</table>
						</td></tr>
					</table>
				</body>
				</html>
				""".formatted(HtmlUtils.htmlEscape(subject), paragraphs);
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
