package com.sabya.ratelimiter.domain;


public record ConsumeResult(
        boolean allowed,
        long limit,
        Long remaining,
        long resetAtEpochSeconds,
        long resetInSeconds
) {
    public static ConsumeResult allow(long limit, long remaining, long resetAtEpochSeconds, long resetInSeconds) {
        return new ConsumeResult(true, limit, remaining, resetAtEpochSeconds, resetInSeconds);
    }

    public static ConsumeResult deny(long limit, long resetAtEpochSeconds, long resetInSeconds) {
        return new ConsumeResult(false, limit, 0L, resetAtEpochSeconds, resetInSeconds);
    }
}
