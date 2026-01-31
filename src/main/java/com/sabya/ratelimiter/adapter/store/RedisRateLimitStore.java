package com.sabya.ratelimiter.adapter.store;

import com.sabya.ratelimiter.application.port.RateLimitStore;
import com.sabya.ratelimiter.domain.AlgorithmType;
import com.sabya.ratelimiter.domain.ConsumeResult;
import com.sabya.ratelimiter.domain.LimitKey;
import com.sabya.ratelimiter.domain.Policy;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;


public class RedisRateLimitStore implements RateLimitStore {

    private static final RedisScript<List> SCRIPT = RedisScript.of(
            new ClassPathResource("redis/rate_limit_consume.lua"),
            List.class
    );

    private final RedisTemplate<String, String> redisTemplate;

    public RedisRateLimitStore(RedisTemplate<String, String> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    @SuppressWarnings("unchecked")
    public ConsumeResult consume(LimitKey key, Policy policy) {
        if (policy.algorithmType() != AlgorithmType.SLIDING_WINDOW && policy.algorithmType() != AlgorithmType.FIXED_WINDOW) {
            throw new UnsupportedOperationException("Only SLIDING_WINDOW and FIXED_WINDOW supported in RedisRateLimitStore");
        }
        String base = key.value() + ":" + policy.id().value();
        String rateLimitKey = base + ":c";
        String expiresAtKey = base + ":exp";
        long nowEpochSeconds = System.currentTimeMillis() / 1000;

        List<Long> result = redisTemplate.execute(
                SCRIPT,
                List.of(rateLimitKey, expiresAtKey),
                String.valueOf(nowEpochSeconds),
                String.valueOf(policy.limit()),
                String.valueOf(policy.windowSeconds())
        );
        if (result == null || result.size() < 5) {
            throw new IllegalStateException("Redis script returned unexpected result: " + result);
        }
        long allowed = result.get(0);
        long limit = result.get(1);
        long remaining = result.get(2);
        long resetAt = result.get(3);
        long resetInSeconds = result.get(4);

        if (allowed == 1) {
            return ConsumeResult.allow(limit, remaining, resetAt, resetInSeconds);
        } else {
            return ConsumeResult.deny(limit, resetAt, resetInSeconds);
        }
    }
}
