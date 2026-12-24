package com.aerotally.iam.service;

import com.aerotally.iam.config.InvitationProperties;
import com.aerotally.iam.service.InvitationMailSender.InvitationMail;
import com.aerotally.iam.generated.model.CreateTeamInvitationResponse;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InvitationMailSenderTest {

    private static InvitationMail sampleMail() {
        return new InvitationMail(
                42L,
                "invitee@demo.aero",
                "<b>受邀</b>同事",
                "签派员",
                "云途航空",
                "演示管理员",
                "https://app.example.com/accept-invite#token=atl_inv_token",
                OffsetDateTime.of(2026, 12, 31, 8, 30, 0, 0, ZoneOffset.UTC));
    }

    private static InvitationProperties enabledProperties() {
        InvitationProperties properties = new InvitationProperties();
        properties.setMailEnabled(true);
        properties.setFrom("invites@example.com");
        properties.setPublicBaseUrl("https://app.example.com/");
        return properties;
    }

    @Test
    void disabledMailReturnsDisabledWithoutTouchingMailSender() {
        InvitationProperties properties = new InvitationProperties();
        JavaMailSender mailSender = mock(JavaMailSender.class);
        InvitationMailSender sender = new InvitationMailSender(mailSender, properties);

        CreateTeamInvitationResponse.EmailDeliveryEnum result = sender.send(sampleMail());

        assertThat(result).isEqualTo(CreateTeamInvitationResponse.EmailDeliveryEnum.DISABLED);
        verify(mailSender, never()).createMimeMessage();
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void enabledMailSendsInvitationLinkAndEscapesHtml() throws Exception {
        InvitationProperties properties = enabledProperties();
        JavaMailSender mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage())
                .thenAnswer(invocation -> new MimeMessage(Session.getInstance(new Properties())));
        InvitationMailSender sender = new InvitationMailSender(mailSender, properties);

        CreateTeamInvitationResponse.EmailDeliveryEnum result = sender.send(sampleMail());

        assertThat(result).isEqualTo(CreateTeamInvitationResponse.EmailDeliveryEnum.SENT);
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        MimeMessage message = captor.getValue();
        assertThat(message.getFrom()[0].toString()).isEqualTo("invites@example.com");
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("invitee@demo.aero");
        assertThat(message.getSubject()).contains("云途航空").contains("签派员").contains("邀请");

        String content = extractText(message);
        assertThat(content).contains("https://app.example.com/accept-invite#token=atl_inv_token");
        assertThat(content).contains("2026-12-31 08:30 UTC");
        assertThat(content).contains("演示管理员");
        String html = content.substring(content.indexOf("<!doctype html>"));
        assertThat(html).contains("&lt;b&gt;受邀&lt;/b&gt;同事");
        assertThat(html).doesNotContain("<b>受邀</b>");
    }

    @Test
    void enabledMailWithoutJavaMailSenderReturnsFailed() {
        InvitationMailSender sender = new InvitationMailSender((JavaMailSender) null, enabledProperties());

        assertThat(sender.send(sampleMail()))
                .isEqualTo(CreateTeamInvitationResponse.EmailDeliveryEnum.FAILED);
    }

    @Test
    void smtpFailureReturnsFailedInsteadOfFailingInvitationCreation() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage())
                .thenAnswer(invocation -> new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("smtp unavailable"))
                .when(mailSender).send(any(MimeMessage.class));
        InvitationMailSender sender = new InvitationMailSender(mailSender, enabledProperties());

        assertThat(sender.send(sampleMail()))
                .isEqualTo(CreateTeamInvitationResponse.EmailDeliveryEnum.FAILED);
    }

    @Test
    void inviteLinkUsesConfiguredPublicBaseUrlAndEncodesToken() {
        InvitationProperties properties = enabledProperties();
        InvitationMailSender sender = new InvitationMailSender((JavaMailSender) null, properties);

        assertThat(sender.buildInviteLink("atl_inv_a+b/c"))
                .isEqualTo("https://app.example.com/accept-invite#token=atl_inv_a%2Bb%2Fc");
    }

    private static String extractText(MimeMessage message) throws Exception {
        Object content = message.getContent();
        StringBuilder builder = new StringBuilder();
        appendContent(content, builder);
        return builder.toString();
    }

    private static void appendContent(Object content, StringBuilder builder) throws Exception {
        if (content instanceof String text) {
            builder.append(text);
        } else if (content instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart part = multipart.getBodyPart(i);
                appendContent(part.getContent(), builder);
            }
        }
    }
}
