package com.sabya.ratelimiter.adapter.store;

import com.sabya.ratelimiter.application.port.RateLimitStore;
import com.sabya.ratelimiter.domain.ConsumeResult;
import com.sabya.ratelimiter.domain.LimitKey;
import com.sabya.ratelimiter.domain.Policy;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;

import java.util.concurrent.TimeUnit;

public class RecentlyRejectedCacheStore implements RateLimitStore {

    private final RateLimitStore delegate;
    private final Cache<String, CachedDeny> recentlyRejected;

    public RecentlyRejectedCacheStore(RateLimitStore delegate, int maxSize) {
        this.delegate = delegate;
        this.recentlyRejected = Caffeine.newBuilder()
                .maximumSize(maxSize)
                .expireAfter(new Expiry<String, CachedDeny>() {
                    @Override
                    public long expireAfterCreate(String key, CachedDeny value, long currentTime) {
                        return TimeUnit.SECONDS.toNanos(value.resetInSeconds);
                    }

                    @Override
                    public long expireAfterUpdate(String key, CachedDeny value, long currentTime, long currentDuration) {
                        return currentDuration;
                    }

                    @Override
                    public long expireAfterRead(String key, CachedDeny value, long currentTime, long currentDuration) {
                        return currentDuration;
                    }
                })
                .build();
    }

    @Override
    public ConsumeResult consume(LimitKey key, Policy policy) {
        String cacheKey = key.value() + ":" + policy.id().value();
        CachedDeny cached = recentlyRejected.getIfPresent(cacheKey);
        if (cached != null) {
            return ConsumeResult.deny(cached.limit, cached.resetAtEpochSeconds, cached.resetInSeconds);
        }

        ConsumeResult result = delegate.consume(key, policy);
        if (!result.allowed()) {
            recentlyRejected.put(cacheKey, new CachedDeny(
                    result.limit(),
                    result.resetAtEpochSeconds(),
                    result.resetInSeconds()
            ));
        }
        return result;
    }

    private record CachedDeny(long limit, long resetAtEpochSeconds, long resetInSeconds) {
    }
}
