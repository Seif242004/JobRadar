package com.jobradar.llmgateway.infra.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jobradar.llmgateway.application.port.ResponseCache.CachedChat;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.Usage;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

class RedisResponseCacheTest {

    @Test
    void vectorsRoundTripThroughBase64() {
        float[] vector = {0.25f, -1.5f, 3.0e-7f, 0f};

        assertThat(RedisResponseCache.decode(RedisResponseCache.encode(vector))).containsExactly(vector);
    }

    @Test
    @SuppressWarnings("unchecked")
    void chatsRoundTripAsJson() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        java.util.Map<String, String> store = new java.util.HashMap<>();
        org.mockito.Mockito.doAnswer(inv -> store.put(inv.getArgument(0), inv.getArgument(1))).when(ops)
                .set(anyString(), anyString(), any(Duration.class));
        when(ops.get(anyString())).thenAnswer(inv -> store.get(inv.<String>getArgument(0)));
        RedisResponseCache cache = new RedisResponseCache(redis, JsonMapper.builder().build(), Clock.systemUTC());
        CachedChat chat = new CachedChat("mock", "echo", ChatMessage.assistant("hi"), FinishReason.STOP,
                Usage.tokens(3, 1));

        cache.putChat("k", chat, Duration.ofHours(1));

        assertThat(cache.getChat("k")).hasValueSatisfying(c -> {
            assertThat(c.message().content()).isEqualTo("hi");
            assertThat(c.finishReason()).isEqualTo(FinishReason.STOP);
            assertThat(c.usage().inputTokens()).isEqualTo(3);
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    void anUnavailableRedisIsTreatedAsAMiss() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        when(ops.multiGet(any())).thenThrow(new RedisConnectionFailureException("down"));
        org.mockito.Mockito.doThrow(new RedisConnectionFailureException("down")).when(ops)
                .set(anyString(), anyString(), any(Duration.class));
        RedisResponseCache cache = new RedisResponseCache(redis, JsonMapper.builder().build(), Clock.systemUTC());

        assertThat(cache.getChat("k")).isEmpty();
        assertThat(cache.getVectors(List.of("a", "b"))).isEmpty();
        cache.putVectors(Map.of("a", new float[] {1}), Duration.ofDays(1));
    }
}
