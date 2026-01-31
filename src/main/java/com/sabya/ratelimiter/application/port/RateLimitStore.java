package com.sabya.ratelimiter.application.port;

import com.sabya.ratelimiter.domain.ConsumeResult;
import com.sabya.ratelimiter.domain.LimitKey;
import com.sabya.ratelimiter.domain.Policy;


@FunctionalInterface
public interface RateLimitStore {

    ConsumeResult consume(LimitKey key, Policy policy);
}
