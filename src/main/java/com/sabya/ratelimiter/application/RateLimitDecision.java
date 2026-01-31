package com.sabya.ratelimiter.application;

import com.sabya.ratelimiter.domain.ConsumeResult;
import com.sabya.ratelimiter.domain.PolicyId;


public record RateLimitDecision(
        boolean allow,
        ConsumeResult result,
        PolicyId policyId
) {
    public static RateLimitDecision allow(ConsumeResult result, PolicyId policyId) {
        return new RateLimitDecision(true, result, policyId);
    }

    public static RateLimitDecision deny(ConsumeResult result, PolicyId policyId) {
        return new RateLimitDecision(false, result, policyId);
    }
}
