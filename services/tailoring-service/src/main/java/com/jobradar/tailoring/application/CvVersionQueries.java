package com.jobradar.tailoring.application;

import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import com.jobradar.tailoring.application.port.CvStorage;
import com.jobradar.tailoring.application.port.CvVersionStore;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Reads CV versions and their PDFs. User-facing reads are scoped to the owner, and a version of
 * someone else answers exactly like one that does not exist, so IDs cannot be probed. The internal
 * reads (application-service attaching a CV) are not scoped: the caller holds a service token.
 */
public class CvVersionQueries {

    /** A stored PDF ready to stream; the caller closes {@code content}. */
    public record Pdf(CvVersion version, InputStream content) {

        /** "cv-acme-<id>.pdf": readable in a download folder, unique per version. */
        public String filename() {
            String company = version.companyName() == null ? "" : version.companyName()
                    .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
            return "cv-" + (company.isEmpty() ? "" : company + "-") + version.id() + ".pdf";
        }
    }

    private final CvVersionStore versions;
    private final CvStorage storage;

    public CvVersionQueries(CvVersionStore versions, CvStorage storage) {
        this.versions = versions;
        this.storage = storage;
    }

    public CvVersion get(UUID userId, UUID id) {
        return versions.find(id).filter(v -> v.ownedBy(userId)).orElseThrow(() -> ApiException.notFound("CV version", id));
    }

    /** Newest first, optionally of one posting. The cursor is the last ID of the previous page. */
    public CursorPage<CvVersion> list(UUID userId, UUID postingId, String cursor, int limit) {
        UUID after = cursor == null || cursor.isBlank() ? null : decode(cursor);
        List<CvVersion> rows = versions.list(userId, postingId, after, limit + 1);
        if (rows.size() <= limit) {
            return CursorPage.of(rows, null);
        }
        List<CvVersion> page = rows.subList(0, limit);
        return CursorPage.of(page, CursorPage.encode(page.getLast().id().toString()));
    }

    public Pdf pdf(UUID userId, UUID id) {
        return open(get(userId, id));
    }

    public CvVersion getInternal(UUID id) {
        return versions.find(id).orElseThrow(() -> ApiException.notFound("CV version", id));
    }

    public Pdf pdfInternal(UUID id) {
        return open(getInternal(id));
    }

    private Pdf open(CvVersion version) {
        if (!version.ready()) {
            throw ApiException.conflict("cv-not-ready", "CV not ready",
                    "CV version " + version.id() + " is " + version.status() + "; its PDF does not exist yet");
        }
        InputStream content = storage.open(version.pdfKey())
                .orElseThrow(() -> ApiException.notFound("PDF of CV version", version.id()));
        return new Pdf(version, content);
    }

    private static UUID decode(String cursor) {
        try {
            return UUID.fromString(CursorPage.decode(cursor));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("invalid-cursor", "Invalid cursor", "the cursor is not one this API issued");
        }
    }
}
