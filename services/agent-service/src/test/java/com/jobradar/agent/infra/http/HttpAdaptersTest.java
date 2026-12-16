package com.jobradar.agent.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.agent.application.port.DownstreamException;
import com.jobradar.agent.testing.FakeServices;
import com.jobradar.agent.testing.FakeServices.Response;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Each adapter against a fake service: paths, query parameters, bodies, tokens and error mapping. */
class HttpAdaptersTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    private static final UUID POSTING = UUID.fromString("0193e0a0-0000-7000-8000-0000000000aa");

    private final FakeServices services = new FakeServices();

    @AfterEach
    void stop() {
        services.close();
    }

    private RestClient client(String token) {
        return RestClient.builder().baseUrl(services.url()).defaultHeader("Authorization", "Bearer " + token).build();
    }

    @Test
    void matchingSearchesListsExplainsAndRecordsFeedback() {
        services.json("GET /search/semantic", "{\"items\": []}")
                .json("GET /matches", "{\"items\": [], \"nextCursor\": null}")
                .json("GET /matches/" + POSTING, "{\"postingId\": \"" + POSTING + "\", \"fitScore\": 72}")
                .json("POST /matches/" + POSTING + "/feedback", "{\"kind\": \"NOT_INTERESTED\"}");
        HttpMatchingApi matching = new HttpMatchingApi(client("user-jwt"), JSON);

        matching.search("backend cairo", 10);
        matching.listMatches("HOT", 5);
        matching.listMatches(null, 20);
        assertThat(matching.match(POSTING).path("fitScore").asInt()).isEqualTo(72);
        matching.recordFeedback(POSTING, "NOT_INTERESTED");

        assertThat(services.requests).extracting(FakeServices.Request::query)
                .containsExactly("q=backend%20cairo&limit=10", "limit=5&band=HOT", "limit=20", null, null);
        assertThat(services.requests.getLast().body()).isEqualTo("{\"kind\":\"NOT_INTERESTED\"}");
        assertThat(services.requests).extracting(FakeServices.Request::authorization).containsOnly("Bearer user-jwt");
    }

    @Test
    void ingestionTailoringAndApplicationsUseTheirPaths() {
        UUID base = UUID.randomUUID();
        services.json("GET /postings/" + POSTING, "{\"id\": \"" + POSTING + "\"}")
                .json("POST /cv-versions", "{\"id\": \"v1\"}")
                .json("GET /ats/" + POSTING, "{\"items\": []}")
                .json("POST /applications", "{\"id\": \"a1\", \"status\": \"PROPOSED\"}")
                .json("GET /applications/stats", "{\"proposed\": 1}");

        new HttpIngestionApi(client("user-jwt"), JSON).posting(POSTING);
        HttpTailoringApi tailoring = new HttpTailoringApi(client("user-jwt"), JSON);
        tailoring.createCvVersion(POSTING, base);
        tailoring.createCvVersion(POSTING, null);
        tailoring.compareBaseCvs(POSTING);
        HttpApplicationApi applications = new HttpApplicationApi(client("user-jwt"), JSON);
        JsonNode proposed = applications.propose(JSON.createObjectNode().put("postingId", POSTING.toString()));
        applications.stats();

        assertThat(proposed.path("status").asString()).isEqualTo("PROPOSED");
        // application-service marks the proposal as the agent's only from this header.
        assertThat(services.requestsTo("/applications")).extracting(FakeServices.Request::proposedBy)
                .containsExactly("agent", null);
        assertThat(services.requests).extracting(r -> r.method() + " " + r.path()).containsExactly(
                "GET /postings/" + POSTING, "POST /cv-versions", "POST /cv-versions", "GET /ats/" + POSTING,
                "POST /applications", "GET /applications/stats");
        assertThat(JSON.readTree(services.requests.get(1).body()).path("baseCvId").asString()).isEqualTo(base.toString());
        assertThat(JSON.readTree(services.requests.get(2).body()).has("baseCvId")).isFalse();
        // The agent's only write to application-service creates a PROPOSED application; nothing else exists.
        assertThat(services.requests).noneMatch(r -> r.path().matches(".*(approve|send|submit).*"));
    }

    @Test
    void profileReadsWithTheUserTokenAndWritesDraftsWithTheServiceToken() {
        services.json("GET /profiles/me", "{\"userId\": \"" + USER + "\"}")
                .json("POST /internal/profiles/" + USER + "/bullets/drafts", "{\"created\": 2}")
                .json("POST /internal/profiles/" + USER + "/suggestions", "{\"accepted\": 1}");
        HttpProfileApi profile = new HttpProfileApi(client("user-jwt"), client("service-token"), JSON);

        profile.me();
        profile.addBulletDrafts(USER, JSON.createObjectNode());
        profile.suggest(USER, JSON.createObjectNode());

        assertThat(services.requests).extracting(FakeServices.Request::authorization)
                .containsExactly("Bearer user-jwt", "Bearer service-token", "Bearer service-token");
    }

    @Test
    void aProblemBecomesADownstreamExceptionWithItsDetail() {
        services.on("GET /matches/" + POSTING, r -> new Response(404,
                "{\"type\":\"https://jobradar.dev/problems/not-found\",\"title\":\"Not found\",\"status\":404,"
                        + "\"detail\":\"no match for this posting\"}"));
        services.on("GET /applications/stats", r -> new Response(500, "oops"));

        assertThatThrownBy(() -> new HttpMatchingApi(client("t"), JSON).match(POSTING))
                .isInstanceOfSatisfying(DownstreamException.class, e -> {
                    assertThat(e.notFound()).isTrue();
                    assertThat(e.service()).isEqualTo("matching-service");
                    assertThat(e.getMessage()).isEqualTo("no match for this posting");
                });
        assertThatThrownBy(() -> new HttpApplicationApi(client("t"), JSON).stats())
                .isInstanceOfSatisfying(DownstreamException.class, e -> {
                    assertThat(e.status()).isEqualTo(500);
                    assertThat(e.getMessage()).isEqualTo("HTTP 500");
                });
    }

    @Test
    void anUnreachableServiceIsStatusZero() {
        RestClient nowhere = RestClient.builder().baseUrl("http://127.0.0.1:1").build();

        assertThatThrownBy(() -> new HttpIngestionApi(nowhere, JSON).posting(POSTING))
                .isInstanceOfSatisfying(DownstreamException.class, e -> assertThat(e.status()).isZero());
    }
}
