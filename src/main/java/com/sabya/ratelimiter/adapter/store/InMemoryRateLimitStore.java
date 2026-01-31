package com.sabya.ratelimiter.adapter.store;

import com.sabya.ratelimiter.application.port.RateLimitStore;
import com.sabya.ratelimiter.domain.AlgorithmType;
import com.sabya.ratelimiter.domain.ConsumeResult;
import com.sabya.ratelimiter.domain.LimitKey;
import com.sabya.ratelimiter.domain.Policy;

import java.util.concurrent.ConcurrentHashMap;

public class InMemoryRateLimitStore implements RateLimitStore {

    private final ConcurrentHashMap<String, WindowState> stateByKey = new ConcurrentHashMap<>();

    @Override
    public ConsumeResult consume(LimitKey key, Policy policy) {
        if (policy.algorithmType() != AlgorithmType.SLIDING_WINDOW) {
            throw new UnsupportedOperationException("Only SLIDING_WINDOW supported in InMemoryRateLimitStore");
        }
        String storeKey = key.value() + ":" + policy.id().value();
        long nowEpochSeconds = System.currentTimeMillis() / 1000;
        long limit = policy.limit();
        long windowSeconds = policy.windowSeconds();

        WindowState state = stateByKey.compute(storeKey, (k, current) -> {
            if (current == null || nowEpochSeconds >= current.windowEndEpochSeconds) {
                long windowEnd = nowEpochSeconds + windowSeconds;
                return new WindowState(1, windowEnd);
            }
            current.count++;
            return current;
        });

        long resetAt = state.windowEndEpochSeconds;
        long resetInSeconds = Math.max(0, resetAt - nowEpochSeconds);

        if (state.count > limit) {
            return ConsumeResult.deny(limit, resetAt, resetInSeconds);
        }
        long remaining = limit - state.count;
        return ConsumeResult.allow(limit, remaining, resetAt, resetInSeconds);
    }

    private static final class WindowState {
        long count;
        final long windowEndEpochSeconds;

        WindowState(long count, long windowEndEpochSeconds) {
            this.count = count;
            this.windowEndEpochSeconds = windowEndEpochSeconds;
        }
    }
}
