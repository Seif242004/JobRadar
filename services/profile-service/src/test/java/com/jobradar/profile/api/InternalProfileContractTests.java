package com.jobradar.profile.api;

import static com.jobradar.profile.api.SliceSupport.NOW;
import static com.jobradar.profile.api.SliceSupport.USER;
import static com.jobradar.profile.api.SliceSupport.service;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.profile.application.BulletService;
import com.jobradar.profile.application.ProfileQueryService;
import com.jobradar.profile.application.SuggestionService;
import com.jobradar.profile.application.view.BaseCvView;
import com.jobradar.profile.application.view.BulletView;
import com.jobradar.profile.application.view.HeaderView;
import com.jobradar.profile.application.view.PreferencesView;
import com.jobradar.profile.application.view.ProfileView;
import com.jobradar.profile.application.view.TrackView;
import com.jobradar.profile.application.view.WatchlistView;
import com.jobradar.profile.domain.CareerField;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.Education;
import com.jobradar.profile.domain.GroupDetail;
import com.jobradar.profile.domain.JobType;
import com.jobradar.profile.domain.Level;
import com.jobradar.profile.domain.Link;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Pins {@code GET /internal/profiles/{userId}} to {@code contracts/internal-profile.json}. Matching,
 * tailoring and application-service read that same file in their client tests, so a change in this
 * shape fails here first and then shows which consumer it breaks.
 */
@WebMvcTest(InternalProfileController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class InternalProfileContractTests {

    static final UUID BULLET = UUID.fromString("0193e0a0-0000-7000-8000-0000000000b1");
    static final UUID BASE_CV = UUID.fromString("0193e0a0-0000-7000-8000-0000000000c1");
    static final UUID TRACK = UUID.fromString("0193e0a0-0000-7000-8000-0000000000d1");
    static final UUID WATCH = UUID.fromString("0193e0a0-0000-7000-8000-0000000000e1");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ProfileQueryService queries;

    @MockitoBean
    SuggestionService suggestions;

    @MockitoBean
    BulletService bullets;

    @Test
    void theInternalProfileMatchesTheContractFixture() throws Exception {
        given(queries.forService(USER)).willReturn(contractProfile());

        mvc.perform(get("/internal/profiles/{userId}", USER).with(service()))
                .andExpect(status().isOk())
                .andExpect(content().json(fixture("internal-profile.json"), JsonCompareMode.STRICT));
    }

    static ProfileView contractProfile() {
        var header = new HeaderView("Nour Hassan", "Backend engineer (Java, Spring Boot)", "nour@example.com",
                "+20 100 000 0000", "Cairo, Egypt", List.of(new Link("GitHub", "https://github.com/example")),
                List.of(new Education("Cairo University", "BSc Computer Science", "2022", "2026", null)),
                List.of("Arabic", "English"),
                List.of(new GroupDetail("Acme - Backend Intern", "Jun 2025 - Sep 2025", "Payments team")));
        var preferences = new PreferencesView(List.of("Backend Engineer"), List.of(Level.INTERN, Level.JUNIOR),
                List.of("Cairo"), List.of(RemotePolicy.REMOTE, RemotePolicy.HYBRID),
                List.of(JobType.FULL_TIME, JobType.INTERNSHIP), 21, List.of("senior"), "Africa/Cairo", 10,
                Instant.parse("2026-12-01T12:00:00Z"), List.of(CareerField.TECH, CareerField.FINANCE),
                true);
        var bullet = new BulletView(BULLET, BulletSection.EXPERIENCE, "Acme - Backend Intern",
                "Built 15+ REST services with Spring Boot.", List.of("spring-boot"), List.of("Spring Boot"),
                List.of("15+"), 3, 0, BulletStatus.ACTIVE, BulletSource.MANUAL, NOW);
        return new ProfileView(USER, header, preferences, List.of(bullet),
                List.of(new BaseCvView(BASE_CV, "Backend CV", TRACK, List.of(BULLET))),
                List.of(new TrackView(TRACK, "Backend", List.of("Backend Engineer"), List.of("java", "spring"),
                        BASE_CV, true)),
                List.of(new WatchlistView(WATCH, "Instabug", "https://instabug.com/careers", null)), NOW);
    }

    static String fixture(String name) throws IOException {
        return new ClassPathResource("contracts/" + name).getContentAsString(StandardCharsets.UTF_8);
    }
}
