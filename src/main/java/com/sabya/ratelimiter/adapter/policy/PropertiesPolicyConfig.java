package com.sabya.ratelimiter.adapter.policy;

import com.sabya.ratelimiter.application.port.PolicyConfig;
import com.sabya.ratelimiter.domain.AlgorithmType;
import com.sabya.ratelimiter.domain.Policy;
import com.sabya.ratelimiter.domain.PolicyId;

import java.util.Optional;


public class PropertiesPolicyConfig implements PolicyConfig {

    private final RateLimitPolicyProperties properties;

    public PropertiesPolicyConfig(RateLimitPolicyProperties properties) {
        this.properties = properties;
    }

    @Override
    public Optional<Policy> getPolicy(PolicyId policyId) {
        RateLimitPolicyProperties.PolicyEntry entry = properties.getPolicies().get(policyId.value());
        if (entry == null) {
            return Optional.empty();
        }
        AlgorithmType algorithm = AlgorithmType.valueOf(entry.getAlgorithm().toUpperCase().replace("-", "_"));
        return Optional.of(Policy.of(policyId, entry.getLimit(), entry.getWindowSeconds(), algorithm));
    }
}
