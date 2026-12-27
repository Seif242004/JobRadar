package com.jobradar.ingestion.api;

import static com.jobradar.ingestion.api.ApiFixtures.admin;
import static com.jobradar.ingestion.api.ApiFixtures.user;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.ingestion.application.CompanyTrackingService;
import com.jobradar.ingestion.application.SourceService;
import com.jobradar.ingestion.application.SourceStats;
import com.jobradar.ingestion.application.SourceStatsService;
import com.jobradar.ingestion.application.SourceView;
import com.jobradar.ingestion.domain.RunStatus;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.domain.SourceHealth;
import com.jobradar.ingestion.domain.SourceRun;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SourceController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class SourceControllerTests {

    private static final UUID RUN = UUID.fromString("0190a5b2-0000-7000-8000-0000000000bb");
    private static final Instant STARTED = Instant.parse("2026-11-10T12:00:00Z");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    SourceService sources;

    @MockitoBean
    CompanyTrackingService tracking;

    @MockitoBean
    SourceStatsService stats;

    @Test
    void anyoneSignedInCanTrackACompanyAndSeesItsCompanyName() throws Exception {
        SourceDefinition careem = new SourceDefinition("greenhouse:careem", "greenhouse",
                new SourceConfig(Map.of("boardToken", "careem", "companyName", "Careem", "trackedBy", "u")), true,
                "PT6H", 4, null, null);
        given(tracking.track(any(), any(), any())).willReturn(new CompanyTrackingService.Tracked(
                new SourceView(careem, true, null, false, SourceHealth.WAITING), true));

        mvc.perform(post("/sources/track").with(user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://careem.com/careers\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value("greenhouse:careem"))
                .andExpect(jsonPath("$.companyName").value("Careem"))
                .andExpect(jsonPath("$.tracked").value(true))
                .andExpect(jsonPath("$.config").doesNotExist());
    }

    @Test
    void onlyAnAdminSeesWhatEachSourceBrings() throws Exception {
        given(stats.stats()).willReturn(new SourceStats(STARTED, 12, 3,
                List.of(new SourceStats.PerSource("lever:bosta", 12, 3))));

        mvc.perform(get("/sources/stats").with(user())).andExpect(status().isForbidden());
        mvc.perform(get("/sources/stats").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openJobs").value(12))
                .andExpect(jsonPath("$.sources[0].key").value("lever:bosta"))
                .andExpect(jsonPath("$.sources[0].newToday").value(3));
    }

    @Test
    void aSwitchedOffSourceSaysWhy() throws Exception {
        SourceDefinition maxab = new SourceDefinition("breezy:maxab", "breezy",
                new SourceConfig(Map.of("companyName", "MaxAB", "offReason", "closed")), false, "PT1H", 4, null, null);
        given(sources.list()).willReturn(List.of(new SourceView(maxab, true, null, false, SourceHealth.OFF)));

        mvc.perform(get("/sources").with(user())).andExpect(jsonPath("$.items[0].offReason").value("closed"));
    }

    private static SourceRun run() {
        return new SourceRun(RUN, "gmail:alerts", STARTED, STARTED.plusSeconds(5), RunStatus.SUCCEEDED, 3, 2, 1, 0, null);
    }

    @Test
    void listsSourcesWithoutTheirConfig() throws Exception {
        SourceDefinition gmail = new SourceDefinition("gmail:alerts", "gmail",
                new SourceConfig(Map.of("label", "JobRadar")), true, "PT5M", 60, STARTED, null);
        given(sources.list()).willReturn(List.of(new SourceView(gmail, false, run(), false, SourceHealth.NEEDS_SETUP)));

        mvc.perform(get("/sources").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].key").value("gmail:alerts"))
                .andExpect(jsonPath("$.items[0].configured").value(false))
                .andExpect(jsonPath("$.items[0].lastRun.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.items[0].health").value("NEEDS_SETUP"))
                .andExpect(jsonPath("$.items[0].paused").value(false))
                .andExpect(jsonPath("$.items[0].config").doesNotExist());
    }

    @Test
    void anAdminCanStartARun() throws Exception {
        given(sources.trigger("remotive:all")).willReturn(RUN);

        mvc.perform(post("/sources/{key}/run", "remotive:all").with(admin()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.runId").value(RUN.toString()))
                .andExpect(jsonPath("$.sourceKey").value("remotive:all"));
    }

    @Test
    void anAdminCanPauseASourceAndAUserCannot() throws Exception {
        mvc.perform(put("/sources/{key}/paused", "bayt:egypt-uae-tech").with(admin())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"paused\":true}"))
                .andExpect(status().isNoContent());
        then(sources).should().setPaused("bayt:egypt-uae-tech", true);

        mvc.perform(put("/sources/{key}/paused", "bayt:egypt-uae-tech").with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"paused\":false}"))
                .andExpect(status().isForbidden());
        then(sources).should(never()).setPaused("bayt:egypt-uae-tech", false);
    }

    @Test
    void aUserCannotStartARun() throws Exception {
        mvc.perform(post("/sources/{key}/run", "remotive:all").with(user())).andExpect(status().isForbidden());

        then(sources).should(never()).trigger(any());
    }

    @Test
    void aRunningSourceIsAConflict() throws Exception {
        given(sources.trigger("remotive:all"))
                .willThrow(ApiException.conflict("source-running", "Source already running", "running"));

        mvc.perform(post("/sources/{key}/run", "remotive:all").with(admin())).andExpect(status().isConflict());
    }

    @Test
    void listsRunsNewestFirst() throws Exception {
        given(sources.runs("gmail:alerts", null, 5)).willReturn(CursorPage.of(List.of(run()), null));

        mvc.perform(get("/sources/{key}/runs", "gmail:alerts").param("limit", "5").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(RUN.toString()))
                .andExpect(jsonPath("$.items[0].created").value(2));
    }
}
