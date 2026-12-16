package com.jobradar.application.infra.mail;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.application.domain.OutgoingEmail;
import jakarta.mail.BodyPart;
import jakarta.mail.Message;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class MimeMessagesTest {

    private static final Instant DATE = Instant.parse("2026-12-16T10:00:00Z");
    private static final byte[] PDF = "%PDF-1.7 fake cv".getBytes(StandardCharsets.US_ASCII);

    @Test
    void buildsTextPlusPdfAttachmentThatParsesBack() throws Exception {
        OutgoingEmail email = new OutgoingEmail("seif@example.com", "jobs@acme.example",
                "Application: Backend Engineer - Seif Tamer", "Dear team,\n\nMy CV is attached.\n", "Seif_Tamer_CV.pdf",
                PDF, Map.of("X-JobRadar-Application-Id", "0193e0a0-0000-7000-8000-00000000000a"));

        MimeMessage parsed = parse(MimeMessages.render(email, null, DATE));

        assertThat(parsed.getFrom()[0].toString()).isEqualTo("seif@example.com");
        assertThat(parsed.getRecipients(Message.RecipientType.TO)).extracting(Object::toString)
                .containsExactly("jobs@acme.example");
        assertThat(parsed.getSubject()).isEqualTo("Application: Backend Engineer - Seif Tamer");
        assertThat(parsed.getSentDate().toInstant()).isEqualTo(DATE);
        assertThat(parsed.getHeader("X-JobRadar-Application-Id")).containsExactly("0193e0a0-0000-7000-8000-00000000000a");
        assertThat(parsed.getMessageID()).isNotBlank();
        assertThat(parsed.getContentType()).startsWith("multipart/mixed");

        MimeMultipart parts = (MimeMultipart) parsed.getContent();
        assertThat(parts.getCount()).isEqualTo(2);
        BodyPart text = parts.getBodyPart(0);
        assertThat(text.getContentType()).contains("text/plain").containsIgnoringCase("charset=UTF-8");
        assertThat(text.getContent()).isEqualTo("Dear team,\n\nMy CV is attached.\n");
        BodyPart attachment = parts.getBodyPart(1);
        assertThat(attachment.getDisposition()).isEqualTo(Part.ATTACHMENT);
        assertThat(attachment.getFileName()).isEqualTo("Seif_Tamer_CV.pdf");
        assertThat(attachment.getContentType()).startsWith("application/pdf");
        try (InputStream in = attachment.getInputStream()) {
            assertThat(in.readAllBytes()).isEqualTo(PDF);
        }
    }

    @Test
    void nonAsciiSubjectsAndNamesAreEncodedNotSentRaw() throws Exception {
        OutgoingEmail email = new OutgoingEmail(null, "jobs@acme.example", "Candidature : Ingénieur – سيف تامر",
                "Bonjour, مرحبا", "سيف_CV.pdf", PDF, Map.of());

        byte[] raw = MimeMessages.render(email, null, DATE);
        String headers = new String(raw, StandardCharsets.US_ASCII).split("\r\n\r\n", 2)[0];
        MimeMessage parsed = parse(raw);

        assertThat(headers).contains("Subject: =?UTF-8?").doesNotContain("Ingénieur");
        assertThat(parsed.getSubject()).isEqualTo("Candidature : Ingénieur – سيف تامر");
        MimeMultipart parts = (MimeMultipart) parsed.getContent();
        assertThat(parts.getBodyPart(0).getContent()).isEqualTo("Bonjour, مرحبا");
        assertThat(jakarta.mail.internet.MimeUtility.decodeText(parts.getBodyPart(1).getFileName()))
                .isEqualTo("سيف_CV.pdf");
    }

    @Test
    void withoutASenderFromIsLeftForGmailOrTakenFromTheFallback() throws Exception {
        OutgoingEmail email = new OutgoingEmail(null, "jobs@acme.example", "s", "b", null, null, Map.of());

        assertThat(parse(MimeMessages.render(email, null, DATE)).getFrom()).isNull();
        assertThat(parse(MimeMessages.render(email, "noreply@jobradar.local", DATE)).getFrom()[0].toString())
                .isEqualTo("noreply@jobradar.local");
        assertThat(((MimeMultipart) parse(MimeMessages.render(email, null, DATE)).getContent()).getCount())
                .as("no attachment part without a CV").isEqualTo(1);
    }

    static MimeMessage parse(byte[] raw) throws Exception {
        return new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(raw));
    }
}
