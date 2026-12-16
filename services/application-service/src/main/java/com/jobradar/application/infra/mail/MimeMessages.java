package com.jobradar.application.infra.mail;

import com.jobradar.application.domain.OutgoingEmail;
import jakarta.activation.DataHandler;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Properties;

/**
 * Renders an {@link OutgoingEmail} as an RFC 5322 message: a UTF-8 text part and the CV as a PDF
 * attachment in {@code multipart/mixed}. Gmail's {@code users.messages.send} takes exactly these bytes
 * (base64url), the SMTP sender hands them to Spring Mail, and the log sender writes them to a file, so
 * every sender delivers the same message.
 */
public final class MimeMessages {

    private static final Session SESSION = session();

    private MimeMessages() {}

    /**
     * @param fallbackFrom used when the email has no sender address; null leaves {@code From} out, which
     *                     Gmail fills with the linked account
     */
    public static MimeMessage build(OutgoingEmail email, String fallbackFrom, Instant date) {
        try {
            MimeMessage message = new MimeMessage(SESSION);
            String from = email.from() != null ? email.from() : fallbackFrom;
            if (from != null) {
                message.setFrom(new InternetAddress(from, true));
            }
            // strict parsing: one address, exactly as MailTarget validated it.
            message.setRecipient(Message.RecipientType.TO, new InternetAddress(email.to(), true));
            // RFC 2047 encoded-word, so "Ingénieur" or "مهندس" survive every mail client.
            message.setSubject(email.subject(), StandardCharsets.UTF_8.name());
            message.setSentDate(Date.from(date));
            for (Map.Entry<String, String> header : email.headers().entrySet()) {
                message.setHeader(header.getKey(), header.getValue());
            }

            MimeBodyPart text = new MimeBodyPart();
            text.setText(email.body(), StandardCharsets.UTF_8.name());
            if (!email.hasAttachment()) {
                message.setContent(new MimeMultipart("mixed", text));
            } else {
                MimeBodyPart attachment = new MimeBodyPart();
                attachment.setDataHandler(new DataHandler(new ByteArrayDataSource(email.attachment(), "application/pdf")));
                attachment.setFileName(email.attachmentName() == null ? "CV.pdf" : email.attachmentName());
                attachment.setDisposition(MimeBodyPart.ATTACHMENT);
                message.setContent(new MimeMultipart("mixed", text, attachment));
            }
            message.saveChanges();
            return message;
        } catch (MessagingException e) {
            throw new IllegalArgumentException("the email could not be built: " + e.getMessage(), e);
        }
    }

    /** The message as the bytes that go on the wire. */
    public static byte[] toBytes(MimeMessage message) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            message.writeTo(out);
            return out.toByteArray();
        } catch (MessagingException | IOException e) {
            throw new IllegalStateException("the email could not be written", e);
        }
    }

    public static byte[] render(OutgoingEmail email, String fallbackFrom, Instant date) {
        return toBytes(build(email, fallbackFrom, date));
    }

    private static Session session() {
        Properties properties = new Properties();
        // Non-ASCII attachment names ("سيف_CV.pdf") are encoded per RFC 2231 rather than sent raw.
        properties.setProperty("mail.mime.encodefilename", "true");
        properties.setProperty("mail.mime.charset", StandardCharsets.UTF_8.name());
        return Session.getInstance(properties);
    }
}
