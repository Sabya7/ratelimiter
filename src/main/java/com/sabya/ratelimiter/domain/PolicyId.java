package com.sabya.ratelimiter.domain;


public record PolicyId(String value) {

    public static PolicyId of(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("PolicyId value must not be null or blank");
        }
        return new PolicyId(value);
    }
}
