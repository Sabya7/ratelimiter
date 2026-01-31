package com.sabya.ratelimiter.domain;

public record Policy(
        PolicyId id,
        long limit,
        long windowSeconds,
        AlgorithmType algorithmType
) {
    public static Policy of(PolicyId id, long limit, long windowSeconds, AlgorithmType algorithmType) {
        if (id == null || limit < 0 || windowSeconds <= 0 || algorithmType == null) {
            throw new IllegalArgumentException("Policy requires id, non-negative limit, positive windowSeconds, and algorithmType");
        }
        return new Policy(id, limit, windowSeconds, algorithmType);
    }
}
