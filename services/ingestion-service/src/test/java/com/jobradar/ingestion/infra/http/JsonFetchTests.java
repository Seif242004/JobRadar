package com.jobradar.ingestion.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.application.port.SourceRateLimitedException;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Fixtures.FakeHttp;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class JsonFetchTests {

    private final FakeHttp http = new FakeHttp();
    private final JsonFetch json = Fixtures.jsonFetch(http);

    @Test
    void parsesJson() {
        http.on("https://api.example.com/jobs", FetchResponse.ok("{\"jobs\":[1,2]}"));

        assertThat(json.get("example", URI.create("https://api.example.com/jobs"), 0).path("jobs").size()).isEqualTo(2);
    }

    @Test
    void aTooManyRequestsAnswerCarriesTheBackOff() {
        http.on("https://api.example.com/jobs", new FetchResponse(429, "", Duration.ofSeconds(120)));

        assertThatThrownBy(() -> json.get("example", URI.create("https://api.example.com/jobs"), 0))
                .isInstanceOfSatisfying(SourceRateLimitedException.class,
                        e -> assertThat(e.retryAfter()).isEqualTo(Duration.ofSeconds(120)));
    }

    @Test
    void errorsAndNonJsonBodiesFail() {
        http.on("https://api.example.com/500", FetchResponse.status(500));
        http.on("https://api.example.com/html", FetchResponse.ok("<html>maintenance</html>"));

        assertThatThrownBy(() -> json.get("example", URI.create("https://api.example.com/500"), 0))
                .isInstanceOf(SourceFetchException.class).hasMessageContaining("500");
        assertThatThrownBy(() -> json.get("example", URI.create("https://api.example.com/html"), 0))
                .isInstanceOf(SourceFetchException.class).hasMessageContaining("not JSON");
    }

    @Test
    void findTreatsNotFoundAsAbsent() {
        http.on("https://api.example.com/jobs/1", FetchResponse.status(404));

        assertThat(json.find("example", URI.create("https://api.example.com/jobs/1"), 0)).isEmpty();
    }
}
