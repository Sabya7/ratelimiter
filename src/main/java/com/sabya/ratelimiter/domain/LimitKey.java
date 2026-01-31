package com.sabya.ratelimiter.domain;


public record LimitKey(String value) {

    public static LimitKey of(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("LimitKey value must not be null or blank");
        }
        return new LimitKey(value);
    }
}
