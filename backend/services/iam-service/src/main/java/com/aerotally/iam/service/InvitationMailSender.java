package com.aerotally.iam.service;

import com.aerotally.iam.config.InvitationProperties;
import com.aerotally.iam.generated.model.CreateTeamInvitationResponse;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Best-effort delivery of invitation emails through the configured SMTP server.
 * Mail is disabled by default; when disabled the invitation link is still returned to the caller.
 * The raw invitation token is only embedded in the email body and is never logged.
 */
@Service
public class InvitationMailSender {

    private static final Logger log = LoggerFactory.getLogger(InvitationMailSender.class);
    private static final DateTimeFormatter EXPIRY_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'");

    private final JavaMailSender mailSender;
    private final InvitationProperties properties;

    @Autowired
    public InvitationMailSender(ObjectProvider<JavaMailSender> mailSenderProvider,
                                InvitationProperties properties) {
        this(mailSenderProvider.getIfAvailable(), properties);
    }

    InvitationMailSender(JavaMailSender mailSender, InvitationProperties properties) {
        this.mailSender = mailSender;
        this.properties = properties;
    }

    public CreateTeamInvitationResponse.EmailDeliveryEnum send(InvitationMail mail) {
        if (!properties.isMailEnabled()) {
            log.info("Invitation email disabled; invitation {} for {} created without sending mail",
                    mail.invitationId(), mail.email());
            return CreateTeamInvitationResponse.EmailDeliveryEnum.DISABLED;
        }
        if (mailSender == null) {
            log.warn("Invitation email is enabled but no JavaMailSender is configured (set SPRING_MAIL_HOST)");
            return CreateTeamInvitationResponse.EmailDeliveryEnum.FAILED;
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            String from = properties.getFrom() == null ? "" : properties.getFrom().trim();
            helper.setFrom(from.isEmpty() ? "no-reply@aerotally.local" : from);
            helper.setTo(mail.email());
            String subject = "【航筹 AeroTally】" + sanitizeHeader(mail.tenantName())
                    + " 邀请你加入团队（" + sanitizeHeader(mail.roleName()) + "）";
            helper.setSubject(subject);
            helper.setText(buildPlainText(mail), buildHtml(mail));
            mailSender.send(message);
            log.info("Invitation email sent; invitation {} delivered to {}",
                    mail.invitationId(), mail.email());
            return CreateTeamInvitationResponse.EmailDeliveryEnum.SENT;
        } catch (Exception ex) {
            log.warn("Invitation email delivery failed; invitation {} to {}: {}",
                    mail.invitationId(), mail.email(), ex.getClass().getSimpleName());
            return CreateTeamInvitationResponse.EmailDeliveryEnum.FAILED;
        }
    }

    public String buildInviteLink(String inviteToken) {
        String base = properties.getPublicBaseUrl() == null ? "" : properties.getPublicBaseUrl().trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.isEmpty()) {
            base = "http://localhost:5174";
        }
        return base + "/accept-invite#token=" + URLEncoder.encode(inviteToken, StandardCharsets.UTF_8);
    }

    private static String buildPlainText(InvitationMail mail) {
        StringBuilder body = new StringBuilder();
        body.append("你好 ").append(mail.displayName()).append("：\n\n");
        body.append(mail.inviterName()).append(" 邀请你以「").append(mail.roleName())
                .append("」身份加入「").append(mail.tenantName()).append("」的航筹 AeroTally 团队。\n\n");
        body.append("请在 ").append(formatExpiry(mail.expiresAt()))
                .append(" 前打开以下链接设置登录密码（链接仅可使用一次）：\n");
        body.append(mail.inviteLink()).append("\n\n");
        body.append("如果这不是你预期的邀请，请忽略本邮件。\n");
        return body.toString();
    }

    private static String buildHtml(InvitationMail mail) {
        String displayName = HtmlUtils.htmlEscape(mail.displayName());
        String inviterName = HtmlUtils.htmlEscape(mail.inviterName());
        String roleName = HtmlUtils.htmlEscape(mail.roleName());
        String tenantName = HtmlUtils.htmlEscape(mail.tenantName());
        String link = HtmlUtils.htmlEscape(mail.inviteLink());
        return """
                <!doctype html>
                <html lang="zh-CN">
                <body style="margin:0;padding:24px;background:#f5f7fa;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI','PingFang SC','Microsoft YaHei',sans-serif;color:#111827;">
                  <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="max-width:560px;margin:0 auto;background:#ffffff;border:1px solid #e5e7eb;border-radius:8px;">
                    <tr><td style="padding:28px 32px;">
                      <h1 style="margin:0 0 16px;font-size:20px;line-height:1.4;">加入 %s</h1>
                      <p style="margin:0 0 12px;font-size:14px;line-height:1.7;">你好 %s：</p>
                      <p style="margin:0 0 16px;font-size:14px;line-height:1.7;">%s 邀请你以「<strong>%s</strong>」身份加入「%s」的航筹 AeroTally 团队。</p>
                      <p style="margin:0 0 20px;font-size:14px;line-height:1.7;">请在 <strong>%s</strong> 前设置登录密码。该链接仅可使用一次。</p>
                      <p style="margin:0 0 24px;">
                        <a href="%s" style="display:inline-block;padding:11px 20px;background:#0f766e;color:#ffffff;text-decoration:none;border-radius:6px;font-size:14px;font-weight:600;">设置密码并加入团队</a>
                      </p>
                      <p style="margin:0 0 8px;font-size:12px;line-height:1.6;color:#6b7280;">如果按钮无法点击，请复制以下链接到浏览器打开：</p>
                      <p style="margin:0 0 20px;font-size:12px;line-height:1.6;word-break:break-all;"><a href="%s" style="color:#0f766e;">%s</a></p>
                      <p style="margin:0;font-size:12px;line-height:1.6;color:#6b7280;">如果这不是你预期的邀请，请忽略本邮件。</p>
                    </td></tr>
                  </table>
                </body>
                </html>
                """.formatted(tenantName, displayName, inviterName, roleName, tenantName,
                formatExpiry(mail.expiresAt()), link, link, link);
    }

    private static String formatExpiry(OffsetDateTime expiresAt) {
        return expiresAt == null ? "" : EXPIRY_FORMAT.format(expiresAt);
    }

    private static String sanitizeHeader(String value) {
        return value == null ? "" : value.replace('\r', ' ').replace('\n', ' ').trim();
    }

    public record InvitationMail(
            long invitationId,
            String email,
            String displayName,
            String roleName,
            String tenantName,
            String inviterName,
            String inviteLink,
            OffsetDateTime expiresAt) {
    }
}
