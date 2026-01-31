package com.sabya.ratelimiter.application.port;

import com.sabya.ratelimiter.domain.PolicyId;
import jakarta.servlet.http.HttpServletRequest;

@FunctionalInterface
public interface PolicyResolver {

    PolicyId resolvePolicyId(HttpServletRequest request);
}
