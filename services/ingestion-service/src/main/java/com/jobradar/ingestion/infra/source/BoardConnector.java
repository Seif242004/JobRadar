package com.jobradar.ingestion.infra.source;

import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.domain.AtsJobRef;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import java.util.List;
import java.util.Optional;

/**
 * Base of the ATS board connectors: one source per company board, configured with
 * {@code boardToken}, optionally {@code companyName}, and optionally {@code keywords}: a word the title must
 * contain, for a company that hires far more than software people, and {@code locations}: places one of which
 * the job's location must name, for a company that hires in many countries. One request lists the whole board, so a
 * posting missing from it really is gone ({@link #completeListing()}).
 *
 * <p>A board that answers 404 (renamed or removed token) fails its run, which shows on
 * {@code GET /sources/{key}/runs}; the other boards are separate sources and run regardless.
 */
abstract class BoardConnector implements SourceConnector, AtsJobSource {

    @Override
    public final boolean completeListing() {
        return true;
    }

    @Override
    public final List<RawPosting> fetch(SourceDefinition source) {
        String token = source.config().require("boardToken");
        List<String> keywords = TextFilters.normalised(source.config().strings("keywords"));
        List<String> places = TextFilters.normalised(source.config().strings("locations"));
        return fetchBoard(token, source.config().string("companyName", token), source.rateLimitPerMinute(),
                source.config()).stream().filter(p -> TextFilters.anyKeyword(p.title(), keywords))
                .filter(p -> TextFilters.openTo(p.location(), places)).toList();
    }

    /** Reads every open posting of one board. */
    abstract List<RawPosting> fetchBoard(String token, String companyName, int perMinute);

    /**
     * Reads one board with the source's other settings. A connector with board options (a country
     * filter) overrides this; the rest ignore the extra settings.
     */
    List<RawPosting> fetchBoard(String token, String companyName, int perMinute, SourceConfig config) {
        return fetchBoard(token, companyName, perMinute);
    }

    /** Default: read the board and pick the job, for ATSs without a single-job endpoint. */
    @Override
    public Optional<RawPosting> fetchJob(AtsJobRef ref, int perMinute) {
        String externalId = externalId(ref.boardToken(), ref.jobId());
        return fetchBoard(ref.boardToken(), null, perMinute).stream()
                .filter(p -> p.externalId().equalsIgnoreCase(externalId))
                .findFirst();
    }

    /** The {@code posting.external_id} a job of this board gets. */
    abstract String externalId(String token, String jobId);
}
