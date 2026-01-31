package com.sabya.ratelimiter.adapter.policy;

import com.sabya.ratelimiter.application.port.PolicyResolver;
import com.sabya.ratelimiter.domain.PolicyId;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Comparator;
import java.util.Map;


public class PathPolicyResolver implements PolicyResolver {

    private static final PolicyId DEFAULT_POLICY_ID = PolicyId.of("default");

    private final RateLimitPolicyProperties properties;

    public PathPolicyResolver(RateLimitPolicyProperties properties) {
        this.properties = properties;
    }

    @Override
    public PolicyId resolvePolicyId(HttpServletRequest request) {
        String uri = request.getRequestURI();
        final String path = uri != null ? uri : "";
        Map<String, String> mappings = properties.getPathPolicyMappings();
        if (mappings == null || mappings.isEmpty()) {
            return DEFAULT_POLICY_ID;
        }
        String policyIdValue = mappings.entrySet().stream()
                .filter(e -> path.startsWith(e.getKey()))
                .max(Comparator.comparingInt(e -> e.getKey().length()))
                .map(Map.Entry::getValue)
                .orElse(DEFAULT_POLICY_ID.value());
        return PolicyId.of(policyIdValue);
    }
}
