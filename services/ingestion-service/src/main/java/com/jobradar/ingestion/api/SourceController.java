package com.jobradar.ingestion.api;

import com.jobradar.ingestion.application.CompanyTrackingService;
import com.jobradar.ingestion.application.SourceService;
import com.jobradar.ingestion.application.SourceStats;
import com.jobradar.ingestion.application.SourceStatsService;
import com.jobradar.ingestion.domain.SourceRun;
import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.CursorPage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Sources and their run history; starting a run by hand is for admins. */
@RestController
@RequestMapping("/sources")
class SourceController {

    private final SourceService sources;
    private final CompanyTrackingService tracking;
    private final SourceStatsService stats;

    SourceController(SourceService sources, CompanyTrackingService tracking, SourceStatsService stats) {
        this.stats = stats;
        this.sources = sources;
        this.tracking = tracking;
    }

    /**
     * Track a company: finds the ATS board behind a careers page and adds it as a source. 201 when
     * it is new, 200 when the server already reads that board.
     */
    @PostMapping("/track")
    ResponseEntity<SourceResponse> track(CurrentUser user, @Valid @RequestBody TrackBody body) {
        CompanyTrackingService.Tracked tracked = tracking.track(user.id(), body.url(), body.companyName());
        SourceResponse response = SourceResponse.of(tracked.source());
        return ResponseEntity.status(tracked.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .location(URI.create("/sources/" + response.key() + "/runs"))
                .body(response);
    }

    record TrackBody(@Size(max = 2048) String url, @Size(max = 200) String companyName) {}

    @GetMapping
    Map<String, List<SourceResponse>> list() {
        return items(sources);
    }

    static Map<String, List<SourceResponse>> items(SourceService sources) {
        return Map.of("items", sources.list().stream().map(SourceResponse::of).toList());
    }

    /** What each source brings: open jobs, new ones today and when a source last ran. */
    @GetMapping("/stats")
    @PreAuthorize("hasRole('ADMIN')")
    SourceStats stats() {
        return stats.stats();
    }

    /** Starts a run now; 202 with the run's ID, which {@code GET /sources/{key}/runs} then shows. */
    @PostMapping("/{key}/run")
    @PreAuthorize("hasRole('ADMIN')")
    ResponseEntity<Map<String, Object>> run(@PathVariable String key) {
        UUID runId = sources.trigger(key);
        return ResponseEntity.accepted()
                .location(URI.create("/sources/" + key + "/runs"))
                .body(Map.of("runId", runId, "sourceKey", key));
    }

    /** Switches a source off or back on from the Sources page; it survives restarts and deploys. */
    @PutMapping("/{key}/paused")
    @PreAuthorize("hasRole('ADMIN')")
    ResponseEntity<Void> pause(@PathVariable String key, @RequestBody PauseBody body) {
        sources.setPaused(key, body.paused());
        return ResponseEntity.noContent().build();
    }

    record PauseBody(boolean paused) {}

    @GetMapping("/{key}/runs")
    CursorPage<SourceRunResponse> runs(@PathVariable String key, @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        CursorPage<SourceRun> page = sources.runs(key, cursor, limit);
        return CursorPage.of(page.items().stream().map(SourceRunResponse::of).toList(), page.nextCursor());
    }
}
