package com.jobradar.matching;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.FeedbackKind;
import com.jobradar.contracts.events.Freshness;
import com.jobradar.contracts.events.PostingClosed;
import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.contracts.events.ProfileChanged;
import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.matching.application.MatchScorer;
import com.jobradar.matching.application.ScoreOptions;
import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.MatchFilters;
import com.jobradar.matching.application.port.MatchSort;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.BandWindow;
import com.jobradar.matching.domain.EligibilityFilter;
import com.jobradar.matching.domain.PostingFacets;
import com.jobradar.matching.domain.FitLevel;
import com.jobradar.matching.domain.MatchingPreferences;
import com.jobradar.matching.domain.NearBullet;
import com.jobradar.matching.domain.PostingSnapshot;
import com.jobradar.matching.domain.UserMatchingProfile;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whole flow against real Postgres (pgvector) and Kafka, with the four downstream services stubbed
 * by a local HTTP server: a profile arrives, a posting is ingested, the match is scored (with the
 * ranker down, so its heuristic stands in and the explanation says so), published, read back, closed, and erased.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@Import(MatchingFlowIT.Topics_.class)
class MatchingFlowIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    static final UUID USER = UUID.randomUUID();
    static final UUID BULLET = UUID.randomUUID();
    static final UUID POSTING = UUID.randomUUID();
    static final Instant FIRST_SEEN = Instant.now().minus(10, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final List<String> CALLS = new CopyOnWriteArrayList<>();
    static final HttpServer STUBS = stubs();

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @DynamicPropertySource
    static void downstreams(DynamicPropertyRegistry registry) {
        String base = "http://localhost:" + STUBS.getAddress().getPort();
        registry.add("jobradar.matching.clients.profile-service", () -> base);
        registry.add("jobradar.matching.clients.ingestion-service", () -> base);
        registry.add("jobradar.matching.clients.llm-gateway", () -> base);
        registry.add("jobradar.matching.clients.ranker-service", () -> base);
        registry.add("jobradar.security.jwks-uri", () -> base + "/jwks");
        registry.add("jobradar.matching.embedding-refresh.enabled", () -> "false");
    }

    @AfterAll
    static void stopStubs() {
        STUBS.stop(0);
    }

    @Test
    void aPostingIsScoredForAUserPublishedShownClosedAndErased() throws Exception {
        try (var producer = producer(); var consumer = consumer()) {
            consumer.subscribe(List.of(Topics.MATCH));

            send(producer, Topics.PROFILE, new ProfileChanged(USER, Set.of(ProfileSection.BULLETS)));
            await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.sql(
                    "select count(*) from bullet_embedding where user_id = :u and embedding is not null")
                    .param("u", USER).query(Long.class).single() == 1);

            send(producer, Topics.POSTING, new PostingIngested(POSTING, "greenhouse", "Acme", "Backend Engineering Intern",
                    "Cairo, Egypt", RemotePolicy.HYBRID, null, FIRST_SEEN, Freshness.HOT));

            List<JsonNode> scored = new ArrayList<>();
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> scored.add(JSON.readTree(r.value())));
                return scored.stream().anyMatch(e -> POSTING.toString().equals(e.path("data").path("postingId").asString()));
            });
            JsonNode event = scored.stream()
                    .filter(e -> POSTING.toString().equals(e.path("data").path("postingId").asString()))
                    .findFirst().orElseThrow();
            assertThat(event.path("type").asString()).isEqualTo("match.scored");
            assertThat(event.path("data").path("band").asString()).isEqualTo("HOT");
            // Embedding 100 and LLM 90; the ranker is down, so its heuristic stands in with its usual weight.
            double heuristic = event.path("data").path("rankerScore").asDouble();
            assertThat(heuristic).isBetween(50.0, 100.0);
            assertThat(event.path("data").path("fitScore").asDouble())
                    .isCloseTo(0.4 * 100 + 0.2 * heuristic + 0.4 * 90, within(1e-6));

            mvc.perform(get("/matches").param("band", "HOT").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].postingId").value(POSTING.toString()))
                    .andExpect(jsonPath("$.items[0].reason").value("Strong Java and Spring Boot match"))
                    .andExpect(jsonPath("$.items[0].kind").value("INTERNSHIP"))
                    .andExpect(jsonPath("$.items[0].seniority").value("STUDENT"))
                    .andExpect(jsonPath("$.items[0].country").value("Egypt"));
            // Every filter at once runs the real SQL, and one that rules the posting out empties the list.
            mvc.perform(get("/matches").with(user()).param("kind", "INTERNSHIP,WORKING_STUDENT")
                            .param("seniority", "STUDENT").param("country", "Egypt").param("remote", "HYBRID")
                            .param("field", "SOFTWARE").param("company", "acm").param("q", "backend")
                            .param("postedWithinDays", "7").param("students", "true"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].postingId").value(POSTING.toString()));
            // The fit level follows the fit score alone (above 85 here), with its own filter and count.
            mvc.perform(get("/matches").with(user()).param("fit", "TOP"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].postingId").value(POSTING.toString()))
                    .andExpect(jsonPath("$.items[0].fitLevel").value("TOP"));
            mvc.perform(get("/matches").with(user()).param("fit", "GOOD"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
            mvc.perform(get("/matches/stats").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.perFit.TOP").value(1))
                    .andExpect(jsonPath("$.perFit.POSSIBLE").value(0));
            mvc.perform(get("/matches").with(user()).param("kind", "FULL_TIME"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
            mvc.perform(get("/matches").with(user()).param("country", "Germany").param("remoteAnywhere", "true"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
            mvc.perform(get("/matches").with(user()).param("salary", "true"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
            mvc.perform(get("/matches").with(user()).param("saved", "true"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
            mvc.perform(get("/matches/facets").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.countries.Egypt").value(1))
                    .andExpect(jsonPath("$.kinds.INTERNSHIP").value(1))
                    .andExpect(jsonPath("$.forStudents").value(1))
                    .andExpect(jsonPath("$.total").value(1));
            mvc.perform(get("/matches/{id}", POSTING).with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.explanation.degraded[0]").value("ranker:unavailable"))
                    .andExpect(jsonPath("$.explanation.weights.ranker").value(0.2))
                    .andExpect(jsonPath("$.explanation.signals.llm").value(90.0))
                    .andExpect(jsonPath("$.explanation.bestBullets[0].text").value("Built a Spring Boot REST API"));
            // Ingestion's trust verdict is kept with the posting, flags included.
            assertThat(jdbc.sql("select array_to_string(trust_flags, ',') || ':' || low_trust from posting_embedding"
                    + " where posting_id = :p").param("p", POSTING).query(String.class).single())
                    .isEqualTo("VAGUE_DESCRIPTION:false");
            mvc.perform(get("/search/semantic").param("q", "spring internship").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].postingId").value(POSTING.toString()));

            send(producer, Topics.POSTING, new PostingClosed(POSTING, "expired"));
            await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.sql(
                    "select closed_at is not null from posting_embedding where posting_id = :p")
                    .param("p", POSTING).query(Boolean.class).single());
            mvc.perform(get("/matches").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());

            send(producer, Topics.USER, new UserDeleted(USER));
            await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.sql(
                    "select (select count(*) from match where user_id = :u) + (select count(*) from bullet_embedding where user_id = :u)")
                    .param("u", USER).query(Long.class).single() == 0);
        }
        assertThat(CALLS).contains("GET /internal/profiles/" + USER, "GET /internal/postings/" + POSTING, "POST /score");
    }

    @Autowired
    MatchStore matches;

    @Autowired
    PostingStore postings;

    @Autowired
    BulletStore bullets;

    @Autowired
    UserProfileStore users;

    @Autowired
    MatchScorer scorer;

    /** The queries that work on many rows at once, against the real tables. */
    @Test
    void matchesAreStoredOnlyWhereTheySuitTheUserAndExpireInTheDatabase() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UserMatchingProfile sara = new UserMatchingProfile(UUID.randomUUID(), Fixtures.student(), List.of(), List.of());
        UserMatchingProfile omar = new UserMatchingProfile(UUID.randomUUID(), new MatchingPreferences(List.of(),
                List.of("SENIOR"), List.of(), List.of(), List.of(), 7, List.of(), List.of("designer"), 0, null),
                List.of(), List.of());
        assertThat(users.findAll()).doesNotContain(sara, omar);
        users.upsert(sara, now);
        users.upsert(omar, now);
        assertThat(users.findAll()).contains(sara, omar);
        assertThat(users.checkedUnderOlderRules(EligibilityFilter.VERSION)).contains(sara, omar);
        users.markChecked(omar.userId(), EligibilityFilter.VERSION);
        assertThat(users.checkedUnderOlderRules(EligibilityFilter.VERSION)).contains(sara).doesNotContain(omar);

        UUID java = UUID.randomUUID();
        UUID design = UUID.randomUUID();
        bullets.upsert(sara.userId(), java, "Built a Java API", "h1", now);
        bullets.upsert(sara.userId(), design, "Drew a poster", "h2", now);
        assertThat(bullets.usersWithPending(null)).contains(sara.userId());
        bullets.saveEmbedding(java, Fixtures.axis(0), "m", now);
        float[] between = new float[1024];
        between[0] = 0.6f;
        between[1] = 0.8f;
        bullets.saveEmbedding(design, between, "m", now);
        assertThat(bullets.usersWithPending("m")).doesNotContain(sara.userId());
        assertThat(bullets.usersWithPending("other")).contains(sara.userId());
        assertThat(bullets.lines(sara.userId())).extracting(BulletStore.PendingBullet::text)
                .containsExactlyInAnyOrder("Built a Java API", "Drew a poster");
        // Without her word, none of her lines may go to the embedding model.
        users.upsert(new UserMatchingProfile(sara.userId(), Fixtures.privateStudent(), List.of(), List.of()), now);
        assertThat(bullets.usersWithPending("other")).doesNotContain(sara.userId());
        users.upsert(sara, now);

        PostingSnapshot fits = dated(now, "Cairo, Egypt", null);
        PostingSnapshot abroad = dated(now, "Berlin, Germany", null);
        PostingSnapshot closing = dated(now, "Cairo, Egypt", now.plusSeconds(3600));
        for (PostingSnapshot p : List.of(fits, abroad, closing)) {
            postings.upsert(p, "hash", now);
            postings.saveEmbedding(p.id(), Fixtures.axis(0), "m", now);
        }
        assertThat(postings.embeddingModels(List.of(fits.id(), UUID.randomUUID()))).containsExactly(Map.entry(fits.id(), "m"));
        assertThat(postings.findAll(List.of(fits.id()))).containsExactly(fits);
        assertThat(postings.outlinesOpenSince(now.minusSeconds(60))).filteredOn(p -> p.id().equals(fits.id()))
                .singleElement().satisfies(p -> {
                    assertThat(p.description()).isNull();
                    assertThat(p.title()).isEqualTo(fits.title());
                });

        // Nearest first, for many users or many postings at once, with the same numbers as one by one.
        var one = bullets.nearest(sara.userId(), fits.id(), 5);
        assertThat(one).extracting(NearBullet::bulletId).containsExactly(java, design);
        assertThat(one.getFirst().similarity()).isCloseTo(1.0, within(1e-3));
        assertThat(one.getLast().similarity()).isCloseTo(0.6, within(1e-3));
        assertThat(bullets.nearestByUser(List.of(sara.userId(), omar.userId()), fits.id(), 5))
                .containsExactly(Map.entry(sara.userId(), one));
        assertThat(bullets.nearestByPosting(sara.userId(), List.of(fits.id(), closing.id()), 1))
                .containsOnlyKeys(fits.id(), closing.id()).allSatisfy((id, l) -> assertThat(l).hasSize(1));

        for (PostingSnapshot p : List.of(fits, abroad, closing)) {
            scorer.scoreForUsers(List.of(sara, omar), p, ScoreOptions.FRESH);
        }
        assertThat(jdbc.sql("select count(*) from match where user_id in (:a, :b)").param("a", sara.userId())
                .param("b", omar.userId()).query(Long.class).single()).isEqualTo(2);
        assertThat(matches.previousByUser(fits.id())).containsOnlyKeys(sara.userId());
        assertThat(matches.previousByPosting(sara.userId())).containsOnlyKeys(fits.id(), closing.id());

        var asSara = jwt().jwt(j -> j.subject(sara.userId().toString()).claim("roles", List.of("USER")));
        // The card's text comes from the stored brief, and the posting page still says why a job is not listed.
        mvc.perform(get("/matches").with(asSara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].brief").value("Open to fresh graduates. Java and Spring Boot."));
        mvc.perform(get("/matches/{id}", abroad.id()).with(asSara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(false))
                .andExpect(jsonPath("$.ineligibleReason").value("Outside Egypt and not remote"));
        mvc.perform(post("/matches/{id}/feedback", abroad.id()).with(asSara).contentType("application/json")
                .content("{\"kind\":\"SAVED\"}")).andExpect(status().isCreated());

        // A list row read before the backfill has stored its brief works it out from the text.
        jdbc.sql("update posting_embedding set brief = null, facets_version = 1 where posting_id = :p")
                .param("p", fits.id()).update();
        mvc.perform(get("/matches/{id}", fits.id()).with(asSara)).andExpect(jsonPath("$.kind").value("INTERNSHIP"));
        assertThat(postings.backfillFacets(10)).isEqualTo(1);
        assertThat(jdbc.sql("select brief from posting_embedding where posting_id = :p").param("p", fits.id())
                .query(String.class).single()).startsWith("Open to fresh graduates.");

        // A row read under older rules is read again, and its brief stays.
        jdbc.sql("update posting_embedding set field = 'OTHER', facets_version = 2 where posting_id = :p")
                .param("p", fits.id()).update();
        assertThat(postings.backfillFacets(10)).isEqualTo(1);
        assertThat(postings.backfillFacets(10)).isZero();
        assertThat(jdbc.sql("select field || ' ' || (brief is not null) || ' ' || facets_version from posting_embedding"
                + " where posting_id = :p").param("p", fits.id()).query(String.class).single())
                .isEqualTo("SOFTWARE true " + PostingFacets.VERSION);

        // Past the deadline the match goes; past the age limit too, unless the user acted on it.
        String before = matches.stamp(sara.userId());
        assertThat(matches.stamp(sara.userId())).isEqualTo(before);
        // Skipped or applied to: out of the fit levels and their counts, still under every match.
        FitLevel level = FitLevel.of(matches.find(sara.userId(), fits.id()).orElseThrow().match().fitScore());
        for (FeedbackKind done : List.of(FeedbackKind.SKIPPED, FeedbackKind.APPLIED)) {
            var untouched = matches.counts(sara.userId(), BandWindow.at(now), now);
            int listed = matches.list(sara.userId(), only(false, level), BandWindow.at(now), null, 10).size();
            matches.setFeedback(sara.userId(), fits.id(), done);
            var counts = matches.counts(sara.userId(), BandWindow.at(now), now);
            assertThat(counts.perFit().get(level)).isEqualTo(untouched.perFit().get(level) - 1);
            assertThat(counts.total()).isEqualTo(untouched.total());
            assertThat(matches.list(sara.userId(), only(false, level), BandWindow.at(now), null, 10)).hasSize(listed - 1);
            matches.clearFeedback(sara.userId(), fits.id());
        }
        // Hidden: out of every list and count but its own, and the stamp says so, there and back.
        var open = matches.counts(sara.userId(), BandWindow.at(now), now);
        matches.setFeedback(sara.userId(), fits.id(), FeedbackKind.HIDDEN);
        assertThat(matches.stamp(sara.userId())).isNotEqualTo(before);
        assertThat(matches.list(sara.userId(), only(false, null), BandWindow.at(now), null, 10))
                .extracting(m -> m.match().postingId()).containsExactly(closing.id());
        assertThat(matches.list(sara.userId(), sorted(true, MatchSort.BEST), BandWindow.at(now), null, 10))
                .extracting(m -> m.match().postingId()).containsExactly(fits.id());
        var hidden = matches.counts(sara.userId(), BandWindow.at(now), now);
        assertThat(hidden.hidden()).isEqualTo(1);
        assertThat(hidden.total()).isEqualTo(open.total() - 1);
        matches.clearFeedback(sara.userId(), fits.id());

        // A search takes every word, wherever it stands in the posting.
        for (var found : Map.of("spring CAIRO", 2, "acme graduates", 2, "spring berlin", 0, "100%", 0).entrySet()) {
            var search = new MatchFilters(null, null, null, found.getKey(), List.of(), List.of(), false, List.of(),
                    List.of(), List.of(), null, null, false, false, false, false, null);
            assertThat(matches.list(sara.userId(), search, BandWindow.at(now), null, 10)).as(found.getKey())
                    .hasSize(found.getValue());
        }

        // Every order, one row a page, gives each row once and in order.
        for (MatchSort sort : List.of(MatchSort.BEST, MatchSort.NEWEST)) {
            var all = matches.list(sara.userId(), sorted(false, sort), BandWindow.at(now), null, 10);
            var paged = new java.util.ArrayList<UUID>();
            MatchStore.Position after = null;
            for (var row = matches.list(sara.userId(), sorted(false, sort), BandWindow.at(now), after, 1); !row.isEmpty();
                    row = matches.list(sara.userId(), sorted(false, sort), BandWindow.at(now), after, 1)) {
                paged.add(row.getFirst().match().postingId());
                after = MatchStore.Position.of(row.getFirst(), sort);
            }
            assertThat(paged).hasSize(2).containsExactlyElementsOf(all.stream().map(m -> m.match().postingId()).toList());
        }
        assertThat(matches.list(sara.userId(), sorted(false, MatchSort.CLOSING), BandWindow.at(now), null, 10))
                .extracting(m -> m.match().postingId()).as("only what still has a deadline ahead").containsExactly(closing.id());
        assertThat(matches.list(sara.userId(), sorted(false, MatchSort.CLOSING),
                BandWindow.at(now.plus(2, ChronoUnit.HOURS)), null, 10)).isEmpty();

        // A saved job that closes soon is given out once, and only when it is saved.
        assertThat(matches.claimSavedClosing(now, now.plus(2, ChronoUnit.DAYS))).isEmpty();
        matches.setFeedback(sara.userId(), closing.id(), FeedbackKind.SAVED);
        assertThat(matches.counts(sara.userId(), BandWindow.at(now), now).saved()).as("with the one abroad").isEqualTo(2);
        assertThat(matches.claimSavedClosing(now, now.plus(2, ChronoUnit.DAYS))).singleElement()
                .satisfies(c -> assertThat(c.postingId()).isEqualTo(closing.id()));
        assertThat(matches.claimSavedClosing(now, now.plus(2, ChronoUnit.DAYS))).isEmpty();
        matches.clearFeedback(sara.userId(), closing.id());

        matches.setFeedback(sara.userId(), fits.id(), FeedbackKind.SAVED);
        assertThat(matches.stamp(sara.userId())).as("a saved match is news to the page").isNotEqualTo(before);
        assertThat(matches.stamp(UUID.randomUUID())).startsWith("0 ");
        assertThat(matches.expire(now)).isZero();
        assertThat(matches.expire(now.plus(2, ChronoUnit.HOURS))).isEqualTo(1);
        assertThat(matches.find(sara.userId(), closing.id())).isEmpty();
        assertThat(matches.expire(now.plus(8, ChronoUnit.DAYS))).isEqualTo(1);
        assertThat(matches.find(sara.userId(), fits.id())).hasValueSatisfying(m -> {
            assertThat(m.match().eligible()).isFalse();
            assertThat(m.match().ineligibleReason()).isEqualTo("Older than 7 days");
            assertThat(m.match().lastFeedback()).isEqualTo("SAVED");
        });
        assertThat(matches.list(sara.userId(), only(true, null), BandWindow.at(now), null, 10))
                .as("a saved job stays under Saved after its age limit")
                .extracting(m -> m.match().postingId()).contains(fits.id());
        assertThat(matches.list(sara.userId(), only(false, null), BandWindow.at(now), null, 10)).isEmpty();
        users.delete(sara.userId());
        users.delete(omar.userId());
    }

    private static MatchFilters sorted(boolean hidden, MatchSort sort) {
        return new MatchFilters(null, null, null, null, List.of(), List.of(), false, List.of(), List.of(), List.of(),
                null, null, false, false, false, hidden, sort);
    }

    private static MatchFilters only(boolean saved, FitLevel fit) {
        return new MatchFilters(null, fit, null, null, List.of(), List.of(), false, List.of(), List.of(), List.of(),
                null, null, false, false, saved, false, null);
    }

    private static PostingSnapshot dated(Instant seen, String location, Instant deadline) {
        return new PostingSnapshot(UUID.randomUUID(), "Backend Engineering Intern", "Acme", location, "ONSITE", null, null,
                "Open to fresh graduates. Java and Spring Boot.", 46, "greenhouse", 0.9, false, List.of(), deadline, null,
                seen, null);
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")));
    }

    private static void send(KafkaProducer<String, String> producer, String topic, DomainEvent event) throws Exception {
        producer.send(new ProducerRecord<>(topic, event.key(), JSON.writeValueAsString(EventEnvelope.of(event, "test")))).get();
    }

    private static KafkaProducer<String, String> producer() {
        return new KafkaProducer<>(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()),
                new StringSerializer(), new StringSerializer());
    }

    private static KafkaConsumer<String, String> consumer() {
        return new KafkaConsumer<>(Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "flow-it", ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer());
    }

    /** profile-service, ingestion-service, llm-gateway and ranker-service (which is down). */
    private static HttpServer stubs() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", MatchingFlowIT::handle);
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        CALLS.add(exchange.getRequestMethod() + " " + path);
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if (path.equals("/internal/profiles/" + USER)) {
            respond(exchange, 200, """
                    {"userId":"%s","preferences":{"aiConsent":true,"roles":["Backend Engineer"],"levels":["INTERN","JUNIOR"],
                     "cities":["Cairo"],"remote":["REMOTE","HYBRID","ONSITE"],"jobTypes":["INTERNSHIP","FULL_TIME"],
                     "maxPostingAgeDays":7,"maxYearsExperience":2,"timezone":"Africa/Cairo"},
                     "bullets":[{"id":"%s","text":"Built a Spring Boot REST API","tags":[]}],
                     "tracks":[],"watchlist":[]}
                    """.formatted(USER, BULLET));
        } else if (path.equals("/internal/postings/" + POSTING)) {
            respond(exchange, 200, """
                    {"id":"%s","source":"greenhouse","companyName":"Acme","title":"Backend Engineering Intern",
                     "location":"Cairo, Egypt","remotePolicy":"HYBRID","description":"Open to fresh graduates. Java and Spring Boot.",
                     "firstSeenAt":"%s","trust":{"score":0.9,"flags":["VAGUE_DESCRIPTION"],"lowTrust":false}}
                    """.formatted(POSTING, FIRST_SEEN));
        } else if (path.equals("/v1/embeddings")) {
            // Every text gets the same unit vector: cosine 1, so the embedding fit is 100.
            int count = JSON.readTree(body).path("inputs").size();
            String one = "[1.0" + ",0.0".repeat(1023) + "]";
            respond(exchange, 200, "{\"model\":\"stub-embed\",\"dimensions\":1024,\"vectors\":["
                    + String.join(",", Collections.nCopies(count, one)) + "]}");
        } else if (path.equals("/v1/chat")) {
            respond(exchange, 200, "{\"model\":\"stub-chat\",\"message\":{\"role\":\"assistant\",\"content\":"
                    + JSON.writeValueAsString("{\"fit\":90,\"reason\":\"Strong Java and Spring Boot match\"}") + "}}");
        } else if (path.equals("/score")) {
            respond(exchange, 503, "{\"title\":\"down\"}");
        } else {
            respond(exchange, 404, "{}");
        }
    }

    private static void respond(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    /** Created up front so the listeners find their topics at once. */
    @TestConfiguration
    static class Topics_ {

        @Bean
        NewTopic postingTopic() {
            return new NewTopic(Topics.POSTING, 1, (short) 1);
        }

        @Bean
        NewTopic profileTopic() {
            return new NewTopic(Topics.PROFILE, 1, (short) 1);
        }

        @Bean
        NewTopic userTopic() {
            return new NewTopic(Topics.USER, 1, (short) 1);
        }

        @Bean
        NewTopic matchTopic() {
            return new NewTopic(Topics.MATCH, 1, (short) 1);
        }
    }
}
