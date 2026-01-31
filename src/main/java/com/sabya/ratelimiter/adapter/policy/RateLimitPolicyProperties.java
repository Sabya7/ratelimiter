package com.sabya.ratelimiter.adapter.policy;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;


@Getter
@Setter
@ConfigurationProperties(prefix = "rate-limit")
public class RateLimitPolicyProperties {

    private final Map<String, PolicyEntry> policies = new LinkedHashMap<>();

    private Map<String, String> pathPolicyMappings = new LinkedHashMap<>();

    private String storeType = "in-memory";

    private boolean recentlyRejectedCacheEnabled = true;

    private int recentlyRejectedCacheMaxSize = 10_000;

    @Setter
    @Getter
    public static class PolicyEntry {
        private long limit = 100;
        private long windowSeconds = 60;
        private String algorithm = "SLIDING_WINDOW";

    }
}
