package com.jobradar.matching.api;

import com.jobradar.matching.application.MatchQueries;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;
import org.springframework.web.context.request.ServletWebRequest;

/**
 * Lets a browser keep a user's match list and only ask whether it is still current. The page asks again
 * every few minutes while matches change about once an hour, so most answers can be an empty 304: no list
 * read from the database, none written as JSON and none sent.
 *
 * <p>The tag covers the user, the exact request and the store's stamp. Ages, bands and "today" move with
 * the clock alone, so it also changes every {@link #MAX_AGE_ERROR}, and with every new version, since that
 * may answer differently. A restart of the same version changes nothing: the free host stops the server when
 * nobody uses it, so with few users nearly every visit meets a fresh start.
 */
@Component
class MatchCaching {

    /** How far the ages and bands in a kept answer may lag behind the clock. */
    static final Duration MAX_AGE_ERROR = Duration.ofMinutes(15);

    /** Kept by this browser only, and never shown again without asking the server first. */
    private static final CacheControl KEEP_AND_ASK = CacheControl.noCache().cachePrivate();

    private final MatchQueries queries;
    private final Clock clock;
    private final String version = version();

    MatchCaching(MatchQueries queries, Clock clock) {
        this.queries = queries;
        this.clock = clock;
    }

    <T> ResponseEntity<T> unlessUnchanged(UUID userId, ServletWebRequest request, Supplier<T> body) {
        String tag = tag(userId, request);
        if (request.checkNotModified(tag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(tag).cacheControl(KEEP_AND_ASK).build();
        }
        return ResponseEntity.ok().eTag(tag).cacheControl(KEEP_AND_ASK).body(body.get());
    }

    /** How far bands may lag in a list kept for opening the app; the web app keeps counting the ages itself. */
    static final Duration OPENING_MAX_ERROR = Duration.ofHours(1);

    /** Stands for the radar's list and counts, to tell whether what a browser kept is still current. */
    String openingTag(UUID userId, int days) {
        String what = String.join("\n", version, userId.toString(), Integer.toString(days), queries.stamp(userId),
                Long.toString(clock.millis() / OPENING_MAX_ERROR.toMillis()));
        return DigestUtils.md5DigestAsHex(what.getBytes(StandardCharsets.UTF_8));
    }

    /** When this code was built, from its jar; classes that are not in a jar count as new at every start. */
    private static String version() {
        try {
            Path jar = Path.of(MatchCaching.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isRegularFile(jar)) {
                return jar.getFileName() + " " + Files.getLastModifiedTime(jar).toMillis() + " " + Files.size(jar);
            }
        } catch (IOException | URISyntaxException | RuntimeException e) {
            // An unusual class loader: fall through.
        }
        return UUID.randomUUID().toString();
    }

    private String tag(UUID userId, ServletWebRequest request) {
        String what = String.join("\n", version, userId.toString(), request.getRequest().getRequestURI(),
                String.valueOf(request.getRequest().getQueryString()), queries.stamp(userId),
                Long.toString(clock.millis() / MAX_AGE_ERROR.toMillis()));
        // Weak: the gateway may compress the body on the way out.
        return "W/\"" + DigestUtils.md5DigestAsHex(what.getBytes(StandardCharsets.UTF_8)) + "\"";
    }
}
