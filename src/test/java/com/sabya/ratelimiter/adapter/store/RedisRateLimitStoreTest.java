package com.sabya.ratelimiter.adapter.store;

import com.sabya.ratelimiter.domain.AlgorithmType;
import com.sabya.ratelimiter.domain.ConsumeResult;
import com.sabya.ratelimiter.domain.LimitKey;
import com.sabya.ratelimiter.domain.Policy;
import com.sabya.ratelimiter.domain.PolicyId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;


@Testcontainers
@Tag("redis")
class RedisRateLimitStoreTest {

    private static final PolicyId POLICY_ID = PolicyId.of("default");
    private static final Policy POLICY = Policy.of(POLICY_ID, 3L, 60L, AlgorithmType.SLIDING_WINDOW);
    private static final LimitKey KEY = LimitKey.of("rl:ip:1.2.3.4");

    @Container
    @SuppressWarnings("resource")
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    private RedisRateLimitStore store;

    @BeforeEach
    void setUp() {
        LettuceConnectionFactory factory = new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
        factory.afterPropertiesSet();
        RedisTemplate<String, String> template = new RedisTemplate<>();
        template.setConnectionFactory(factory);
        template.setKeySerializer(StringRedisSerializer.UTF_8);
        template.setValueSerializer(StringRedisSerializer.UTF_8);
        template.setHashKeySerializer(StringRedisSerializer.UTF_8);
        template.setHashValueSerializer(StringRedisSerializer.UTF_8);
        template.afterPropertiesSet();
        store = new RedisRateLimitStore(template);
    }

    @Test
    void consume_underLimit_returnsAllowedWithDecreasingRemaining() {
        ConsumeResult r1 = store.consume(KEY, POLICY);
        ConsumeResult r2 = store.consume(KEY, POLICY);
        ConsumeResult r3 = store.consume(KEY, POLICY);

        assertThat(r1.allowed()).isTrue();
        assertThat(r1.remaining()).isEqualTo(2L);
        assertThat(r2.allowed()).isTrue();
        assertThat(r2.remaining()).isEqualTo(1L);
        assertThat(r3.allowed()).isTrue();
        assertThat(r3.remaining()).isEqualTo(0L);
    }

    @Test
    void consume_overLimit_returnsDeniedWithReset() {
        LimitKey key2 = LimitKey.of("rl:ip:2.2.2.2");
        store.consume(key2, POLICY);
        store.consume(key2, POLICY);
        store.consume(key2, POLICY);
        ConsumeResult r4 = store.consume(key2, POLICY);

        assertThat(r4.allowed()).isFalse();
        assertThat(r4.remaining()).isEqualTo(0L);
        assertThat(r4.resetInSeconds()).isGreaterThanOrEqualTo(0);
    }
}
