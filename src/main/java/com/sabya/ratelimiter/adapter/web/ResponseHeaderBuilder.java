package com.sabya.ratelimiter.adapter.web;

import com.sabya.ratelimiter.domain.ConsumeResult;
import com.sabya.ratelimiter.domain.PolicyId;
import jakarta.servlet.http.HttpServletResponse;

public final class ResponseHeaderBuilder {

    private ResponseHeaderBuilder() {
    }

    public static void setHeaders(HttpServletResponse response, ConsumeResult result, PolicyId policyId) {
        response.setHeader("X-RateLimit-Limit", String.valueOf(result.limit()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(result.remaining() != null ? result.remaining() : 0));
        response.setHeader("X-RateLimit-Reset", String.valueOf(result.resetAtEpochSeconds()));
        response.setHeader("RateLimit", "\"" + policyId.value() + "\";r=" + (result.remaining() != null ? result.remaining() : 0) + ";t=" + result.resetInSeconds());
        if (!result.allowed()) {
            response.setHeader("Retry-After", String.valueOf(result.resetInSeconds()));
        }
    }
}
