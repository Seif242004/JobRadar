package com.jobradar.lite;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * What the one-process deploy reads from its environment. Everything has a default except the database.
 *
 * <ul>
 *   <li>{@code DATABASE_URL} (or {@code SUPABASE_DB_URL}): a {@code postgresql://user:password@host:port/db}
 *       URI, as Supabase's "Session pooler" connection string gives it. {@code DB_URL} with
 *       {@code DB_USER} and {@code DB_PASSWORD} (a JDBC URL) works too.</li>
 *   <li>{@code JOBRADAR_SECRET}: the root of every internal secret (service-to-service credentials, the
 *       signing-key and token encryption keys). When unset it is derived from the database password, so
 *       the web host and the refresh job agree without another secret to copy around.</li>
 *   <li>{@code JOBRADAR_MODE}: {@code serve} (default) keeps running; {@code refresh} runs one pass of the
 *       job sources, waits for matching to catch up and exits (the scheduled GitHub Actions job).</li>
 * </ul>
 */
record LiteSettings(String jdbcUrl, String dbUser, String dbPassword, String secret, int port, int poolSize,
        Mode mode, Duration refreshBudget, int catchUpPerService) {

    enum Mode { SERVE, REFRESH }

    static LiteSettings from(Map<String, String> env) {
        String uri = firstNonBlank(env.get("DATABASE_URL"), env.get("SUPABASE_DB_URL"));
        String jdbcUrl;
        String user;
        String password;
        if (uri != null) {
            Database db = parse(uri);
            jdbcUrl = db.jdbcUrl();
            user = db.user();
            password = db.password();
        } else {
            jdbcUrl = firstNonBlank(env.get("DB_URL"), "jdbc:postgresql://localhost:5432/jobradar");
            user = firstNonBlank(env.get("DB_USER"), "postgres");
            password = firstNonBlank(env.get("DB_PASSWORD"), "");
        }
        String secret = firstNonBlank(env.get("JOBRADAR_SECRET"), hmac(password, "jobradar-lite-root"));
        int port = Integer.parseInt(firstNonBlank(env.get("PORT"), "8080"));
        // Flyway holds one connection for its lock and needs a second to migrate, so 1 would deadlock.
        int pool = Math.max(2, Integer.parseInt(firstNonBlank(env.get("LITE_DB_POOL_SIZE"), "2")));
        Mode mode = "refresh".equalsIgnoreCase(env.get("JOBRADAR_MODE")) ? Mode.REFRESH : Mode.SERVE;
        Duration budget = Duration.parse(firstNonBlank(env.get("LITE_REFRESH_BUDGET"), "PT12M"));
        // Older undelivered events each service sends again per refresh pass (CatchUp).
        int catchUp = Math.max(0, Integer.parseInt(firstNonBlank(env.get("LITE_CATCH_UP_PER_SERVICE"), "400")));
        return new LiteSettings(jdbcUrl, user, password, secret, port, pool, mode, budget, catchUp);
    }

    /**
     * How many events the in-process bus may deliver at once. A delivery can need two connections of the
     * same service's pool at the same time: a listener commits, and a listener of that commit (a
     * notification fan-out, for one) opens its own transaction while the first connection is still bound.
     * With as many deliveries as connections, each holds one and waits for another until the pool times
     * out, so the bus stays one below the pool size.
     */
    int eventConcurrency() {
        return Math.max(1, poolSize - 1);
    }

    record Database(String jdbcUrl, String user, String password) {
    }

    /**
     * {@code postgres[ql]://user:pass@host:port/db?params} to a JDBC URL and separate credentials. Parsed by
     * hand, not with {@link URI}, so a password pasted without percent-encoding (with {@code @}, {@code #},
     * {@code /} or {@code ?} in it) still works: the credentials end at the last {@code @}.
     */
    static Database parse(String uri) {
        String value = uri.trim();
        int schemeEnd = value.indexOf("://");
        String scheme = schemeEnd < 0 ? "" : value.substring(0, schemeEnd);
        if (!"postgresql".equals(scheme) && !"postgres".equals(scheme)) {
            throw new IllegalArgumentException("DATABASE_URL must start with postgresql://");
        }
        String rest = value.substring(schemeEnd + 3);
        String user = "postgres";
        String password = "";
        int at = rest.lastIndexOf('@');
        if (at >= 0) {
            String userInfo = rest.substring(0, at);
            int colon = userInfo.indexOf(':');
            user = decode(colon < 0 ? userInfo : userInfo.substring(0, colon));
            password = colon < 0 ? "" : decode(userInfo.substring(colon + 1));
            rest = rest.substring(at + 1);
        }
        int slash = rest.indexOf('/');
        int question = rest.indexOf('?');
        int hostEnd = slash >= 0 ? slash : question >= 0 ? question : rest.length();
        String hostAndPort = rest.substring(0, hostEnd);
        if (hostAndPort.isBlank()) {
            throw new IllegalArgumentException("DATABASE_URL has no host");
        }
        String tail = rest.substring(hostEnd);
        String path = tail.startsWith("/") ? tail : "/postgres" + tail;
        if (path.equals("/") || path.startsWith("/?")) {
            path = "/postgres" + path.substring(1);
        }
        URI.create("postgresql://" + hostAndPort + "/"); // rejects a malformed host or port early
        return new Database("jdbc:postgresql://" + hostAndPort + path, user, password);
    }

    /** The JDBC URL with this service's schema first on the search path. */
    String jdbcUrlFor(String schema) {
        String separator = jdbcUrl.contains("?") ? "&" : "?";
        return jdbcUrl + separator + "currentSchema=" + schema + ",extensions,public"
                + "&ApplicationName=jobradar-" + schema.replace('_', '-');
    }

    /** A stable per-purpose secret derived from {@link #secret()}. */
    String derive(String purpose) {
        return hmac(secret, purpose);
    }

    private static String hmac(String key, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(("jobradar:" + key).getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Percent-decoding for the user and password; unlike form decoding, a {@code +} stays a {@code +}. */
    static String decode(String value) {
        if (value.indexOf('%') < 0) {
            return value;
        }
        try {
            return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException notEncoded) {
            return value; // a raw password that merely contains '%'
        }
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    @Override
    public String toString() {
        // Never print credentials.
        return "LiteSettings[db=" + jdbcUrl.replaceAll("\\?.*", "") + ", user=" + dbUser + ", port=" + port
                + ", pool=" + poolSize + ", mode=" + mode + ", catch-up=" + catchUpPerService + "]";
    }
}
