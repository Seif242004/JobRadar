package com.jobradar.llmgateway.infra.cache;

import com.jobradar.llmgateway.application.port.ResponseCache;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * The response cache in Redis. Chat answers are stored as JSON; vectors as base64 little-endian float32,
 * about a quarter of the size of JSON numbers. Every Redis failure is caught and logged (at most once a
 * minute, so an outage does not flood the logs) and treated as a miss: the cache saves money, it must
 * never cost availability.
 */
public class RedisResponseCache implements ResponseCache {

    private static final Logger log = LoggerFactory.getLogger(RedisResponseCache.class);
    private static final Duration WARN_INTERVAL = Duration.ofMinutes(1);

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final Clock clock;
    private final AtomicReference<Instant> lastWarning = new AtomicReference<>(Instant.EPOCH);

    public RedisResponseCache(StringRedisTemplate redis, JsonMapper json, Clock clock) {
        this.redis = redis;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public Optional<CachedChat> getChat(String key) {
        try {
            String value = redis.opsForValue().get(key);
            return value == null ? Optional.empty() : Optional.of(json.readValue(value, CachedChat.class));
        } catch (RuntimeException e) {
            warn("read", e);
            return Optional.empty();
        }
    }

    @Override
    public void putChat(String key, CachedChat value, Duration ttl) {
        try {
            redis.opsForValue().set(key, json.writeValueAsString(value), ttl);
        } catch (RuntimeException e) {
            warn("write", e);
        }
    }

    @Override
    public Map<String, float[]> getVectors(List<String> keys) {
        Map<String, float[]> found = new HashMap<>();
        if (keys.isEmpty()) {
            return found;
        }
        try {
            List<String> values = redis.opsForValue().multiGet(keys);
            for (int i = 0; values != null && i < keys.size(); i++) {
                if (values.get(i) != null) {
                    found.put(keys.get(i), decode(values.get(i)));
                }
            }
        } catch (RuntimeException e) {
            warn("read", e);
            found.clear();
        }
        return found;
    }

    @Override
    public void putVectors(Map<String, float[]> vectors, Duration ttl) {
        try {
            vectors.forEach((key, vector) -> redis.opsForValue().set(key, encode(vector), ttl));
        } catch (RuntimeException e) {
            warn("write", e);
        }
    }

    static String encode(float[] vector) {
        ByteBuffer buffer = ByteBuffer.allocate(vector.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (float v : vector) {
            buffer.putFloat(v);
        }
        return Base64.getEncoder().encodeToString(buffer.array());
    }

    static float[] decode(String value) {
        ByteBuffer buffer = ByteBuffer.wrap(Base64.getDecoder().decode(value)).order(ByteOrder.LITTLE_ENDIAN);
        float[] vector = new float[buffer.remaining() / Float.BYTES];
        for (int i = 0; i < vector.length; i++) {
            vector[i] = buffer.getFloat();
        }
        return vector;
    }

    private void warn(String operation, RuntimeException e) {
        Instant now = clock.instant();
        Instant last = lastWarning.get();
        if (now.isAfter(last.plus(WARN_INTERVAL)) && lastWarning.compareAndSet(last, now)) {
            log.warn("LLM response cache unavailable ({} failed: {}); serving without cache", operation, e.toString());
        }
    }
}
