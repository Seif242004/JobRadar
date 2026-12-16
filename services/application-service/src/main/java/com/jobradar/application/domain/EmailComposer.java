package com.jobradar.application.domain;

import java.util.Map;

/**
 * Builds the email that goes with the CV (ported from v1). The body is the user's own cover note when
 * they wrote or reviewed one; otherwise a fixed template filled with the posting's title and company and
 * the user's name. Nothing is generated here, so no text the user has not seen can leave in their name.
 */
public final class EmailComposer {

    public static final String APPLICATION_ID_HEADER = "X-JobRadar-Application-Id";

    private EmailComposer() {}

    /**
     * @param senderName  the user's full name from their profile, may be null
     * @param senderEmail the user's address from their profile, may be null
     */
    public static OutgoingEmail compose(Application application, String senderName, String senderEmail, byte[] cvPdf) {
        String title = oneLine(application.postingTitle() == null ? "the open position" : application.postingTitle());
        String company = application.companyName() == null ? "" : oneLine(application.companyName());
        String name = senderName == null ? "" : oneLine(senderName);
        String email = senderEmail == null ? null : MailTarget.parse(senderEmail).orElse(null);

        String body = application.coverNote() != null ? application.coverNote() : defaultBody(title, company, name, email);
        String subject = "Application: " + title + (name.isBlank() ? "" : " - " + name);
        String fileName = (name.isBlank() ? "CV" : name.replaceAll("[^\\p{L}\\p{N}]+", "_") + "_CV") + ".pdf";
        return new OutgoingEmail(email, application.target(), subject, body, fileName, cvPdf,
                Map.of(APPLICATION_ID_HEADER, application.id().toString()));
    }

    /** The short default note, shown to the user in the review queue before they approve. */
    public static String defaultBody(String title, String company, String name, String email) {
        String position = company == null || company.isBlank() ? title : title + " at " + company;
        StringBuilder body = new StringBuilder()
                .append("Dear Hiring Team,\n\n")
                .append("I am writing to apply for the ").append(position).append(" position. My CV is attached.\n\n")
                .append("Thank you for your time and consideration.\n\n")
                .append("Best regards,\n");
        if (name != null && !name.isBlank()) {
            body.append(name).append('\n');
        }
        if (email != null && !email.isBlank()) {
            body.append(email).append('\n');
        }
        return body.toString();
    }

    /** Header values must not contain line breaks, or a posting title could inject headers. */
    static String oneLine(String value) {
        return value.replaceAll("[\\r\\n\\t]+", " ").strip();
    }
}
