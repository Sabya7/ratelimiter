package com.sabya.ratelimiter.application;

import com.sabya.ratelimiter.application.port.KeyResolver;
import com.sabya.ratelimiter.application.port.PolicyConfig;
import com.sabya.ratelimiter.application.port.PolicyResolver;
import com.sabya.ratelimiter.application.port.RateLimitStore;
import com.sabya.ratelimiter.domain.ConsumeResult;
import com.sabya.ratelimiter.domain.LimitKey;
import com.sabya.ratelimiter.domain.Policy;
import com.sabya.ratelimiter.domain.PolicyId;
import jakarta.servlet.http.HttpServletRequest;


public class RateLimitService {

    private final KeyResolver keyResolver;
    private final PolicyResolver policyResolver;
    private final PolicyConfig policyConfig;
    private final RateLimitStore rateLimitStore;

    public RateLimitService(KeyResolver keyResolver, PolicyResolver policyResolver,
                            PolicyConfig policyConfig, RateLimitStore rateLimitStore) {
        this.keyResolver = keyResolver;
        this.policyResolver = policyResolver;
        this.policyConfig = policyConfig;
        this.rateLimitStore = rateLimitStore;
    }

 
    public RateLimitDecision check(HttpServletRequest request) {
        LimitKey key = keyResolver.resolve(request);
        PolicyId policyId = policyResolver.resolvePolicyId(request);
        Policy policy = policyConfig.getPolicy(policyId)
                .orElseThrow(() -> new IllegalStateException("No policy configured for " + policyId.value()));
        ConsumeResult result = rateLimitStore.consume(key, policy);
        return result.allowed()
                ? RateLimitDecision.allow(result, policy.id())
                : RateLimitDecision.deny(result, policy.id());
    }
}
