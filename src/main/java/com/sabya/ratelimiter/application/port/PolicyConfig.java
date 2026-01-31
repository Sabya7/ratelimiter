package com.sabya.ratelimiter.application.port;

import com.sabya.ratelimiter.domain.Policy;
import com.sabya.ratelimiter.domain.PolicyId;

import java.util.Optional;


@FunctionalInterface
public interface PolicyConfig {

    Optional<Policy> getPolicy(PolicyId policyId);
}
