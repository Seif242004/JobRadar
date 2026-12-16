package com.jobradar.ingestion.infra.gmail;

import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceDefinition;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads one Gmail label for job-alert emails (Wuzzuf, Bayt, LinkedIn, Indeed, Glassdoor, Forasna,
 * ATS newsletters) and turns the jobs in them into postings. A Gmail filter that applies the label
 * is the only setup on the mail side.
 *
 * <p>Guardrails: reads only messages carrying the one configured label; only the email is parsed,
 * no board page behind a link is ever requested; nothing in the mailbox is changed; tokens and
 * message content are never logged, only counts.
 *
 * <p>Each run lists the label's messages of the last few days and fetches only those not read
 * before. "Read before" is remembered in memory; after a restart the window is read once more and
 * the pipeline recognises what is already stored (unique on source and external ID).
 */
public class GmailAlertConnector implements SourceConnector {

    public static final String TYPE = "gmail";
    /** Message IDs remembered; older ones fall out and are re-read at most once. */
    private static final int REMEMBERED_MESSAGES = 2000;
    private static final Logger log = LoggerFactory.getLogger(GmailAlertConnector.class);

    private final GmailApi gmail;
    private final AlertParsers parsers;
    private final GmailSettings settings;
    private final Set<String> seen = new LinkedHashSet<>();

    GmailAlertConnector(GmailApi gmail, AlertParsers parsers, GmailSettings settings) {
        this.gmail = gmail;
        this.parsers = parsers;
        this.settings = settings;
    }

    public static GmailAlertConnector overHttp(GmailSettings settings, tools.jackson.databind.json.JsonMapper json) {
        return new GmailAlertConnector(new HttpGmailApi(settings, json), new AlertParsers(), settings);
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean configured() {
        return settings.configured();
    }

    @Override
    public synchronized List<RawPosting> fetch(SourceDefinition source) {
        if (!configured()) {
            return List.of();
        }
        String label = source.config().string("label", settings.label());
        String accessToken;
        try {
            accessToken = gmail.accessToken(settings.refreshToken());
        } catch (GmailAccessException e) {
            throw new SourceFetchException("Gmail: " + e.getMessage(), e);
        }
        Optional<String> labelId = gmail.labelId(accessToken, label);
        if (labelId.isEmpty()) {
            throw new SourceFetchException("Gmail: the mailbox has no label named '" + label + "'");
        }

        List<RawPosting> postings = new ArrayList<>();
        int messages = 0;
        int withoutJobs = 0;
        int skippedItems = 0;
        int lookbackDays = source.config().integer("lookbackDays", settings.lookbackDays());
        int max = source.config().integer("maxMessagesPerRun", settings.maxMessagesPerRun());
        for (String id : gmail.messageIds(accessToken, labelId.get(), lookbackDays, max)) {
            if (seen.contains(id)) {
                continue;
            }
            GmailApi.RawMessage raw = gmail.message(accessToken, id);
            AlertParsers.Parsed parsed = parsers.parse(MailParser.parse(id, raw.rfc822(), raw.receivedAt()));
            remember(id);
            messages++;
            skippedItems += parsed.skipped();
            if (parsed.postings().isEmpty()) {
                withoutJobs++;
            }
            postings.addAll(parsed.postings());
        }
        if (messages > 0) {
            // Counts only: no subject, sender or body ever reaches the log.
            log.info("Gmail alerts: {} new messages, {} postings, {} messages without recognised jobs, {} job links skipped",
                    messages, postings.size(), withoutJobs, skippedItems);
        }
        return postings;
    }

    private void remember(String id) {
        seen.add(id);
        if (seen.size() > REMEMBERED_MESSAGES) {
            var oldest = seen.iterator();
            oldest.next();
            oldest.remove();
        }
    }
}
