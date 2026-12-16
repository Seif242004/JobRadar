package com.jobradar.ingestion.infra.gmail;

/**
 * The one mailbox the alert reader reads, from the environment ({@code GMAIL_CLIENT_ID},
 * {@code GMAIL_CLIENT_SECRET}, {@code GMAIL_REFRESH_TOKEN}; never from files). Without all three
 * the reader reports itself as not configured and its source never runs.
 *
 * @param label             the one Gmail label whose messages are read (a Gmail filter puts the alert emails there)
 * @param lookbackDays      how far back in that label a run looks; a restart re-reads this window once
 * @param maxMessagesPerRun upper bound on messages fetched per run
 */
public record GmailSettings(String clientId, String clientSecret, String refreshToken, String label, int lookbackDays,
        int maxMessagesPerRun, String tokenUrl, String apiUrl) {

    public GmailSettings {
        clientId = blankToEmpty(clientId);
        clientSecret = blankToEmpty(clientSecret);
        refreshToken = blankToEmpty(refreshToken);
        label = label == null || label.isBlank() ? "JobRadar" : label.strip();
        tokenUrl = tokenUrl == null || tokenUrl.isBlank() ? "https://oauth2.googleapis.com/token" : tokenUrl;
        apiUrl = apiUrl == null || apiUrl.isBlank() ? "https://gmail.googleapis.com/gmail/v1" : apiUrl;
    }

    public boolean configured() {
        return !clientId.isEmpty() && !clientSecret.isEmpty() && !refreshToken.isEmpty();
    }

    @Override
    public String toString() {
        // Never print the secret or the token.
        return "GmailSettings[label=" + label + ", configured=" + configured() + "]";
    }

    private static String blankToEmpty(String value) {
        return value == null ? "" : value.strip();
    }
}
