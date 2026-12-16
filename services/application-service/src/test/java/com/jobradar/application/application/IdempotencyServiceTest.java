package com.jobradar.application.application;

import static com.jobradar.application.application.World.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.application.application.IdempotencyService.Response;
import com.jobradar.starter.web.ApiException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class IdempotencyServiceTest {

    private final World world = new World();
    private final AtomicInteger runs = new AtomicInteger();

    @Test
    void aReplayReturnsTheFirstResponseWithoutRunningAgain() {
        Response first = world.idempotency.once(USER, "key-1", "POST /a", this::action);
        Response replay = world.idempotency.once(USER, "key-1", "POST /a", this::action);

        assertThat(replay).isEqualTo(first);
        assertThat(runs).hasValue(1);
    }

    @Test
    void keysArePerUser() {
        world.idempotency.once(USER, "key-1", "POST /a", this::action);
        world.idempotency.once(World.OTHER_USER, "key-1", "POST /a", this::action);

        assertThat(runs).hasValue(2);
    }

    @Test
    void theSameKeyOnAnotherRequestIsAConflict() {
        world.idempotency.once(USER, "key-1", "POST /a", this::action);

        assertThatThrownBy(() -> world.idempotency.once(USER, "key-1", "POST /b", this::action))
                .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("idempotency-key-reused"));
    }

    @Test
    void aKeyStillRunningIsAConflict() {
        world.idempotencyKeys.begin(USER, "key-1", IdempotencyService.sha256("POST /a"), World.NOW);

        assertThatThrownBy(() -> world.idempotency.once(USER, "key-1", "POST /a", this::action))
                .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("request-in-progress"));
    }

    @Test
    void anErrorIsNotStoredSoTheClientCanRetry() {
        assertThatThrownBy(() -> world.idempotency.once(USER, "key-1", "POST /a", () -> {
            throw ApiException.conflict("daily-cap-reached", "cap", "cap");
        })).isInstanceOf(ApiException.class);

        assertThat(world.idempotency.once(USER, "key-1", "POST /a", this::action).status()).isEqualTo(200);
    }

    @Test
    void anExpiredKeyStartsOver() {
        world.idempotency.once(USER, "key-1", "POST /a", this::action);
        world.clock.advance(Duration.ofHours(25));

        world.idempotency.once(USER, "key-1", "POST /b", this::action);

        assertThat(runs).hasValue(2);
        assertThat(world.idempotency.purgeExpired()).isZero();
    }

    private Response action() {
        return new Response(200, "{\"run\":" + runs.incrementAndGet() + "}");
    }
}
