package com.sabya.ratelimiter.config;

import com.sabya.ratelimiter.adapter.key.ApiKeyKeyResolver;
import com.sabya.ratelimiter.adapter.key.CompositeKeyResolver;
import com.sabya.ratelimiter.adapter.key.IpKeyResolver;
import com.sabya.ratelimiter.adapter.policy.PathPolicyResolver;
import com.sabya.ratelimiter.adapter.policy.PropertiesPolicyConfig;
import com.sabya.ratelimiter.adapter.policy.RateLimitPolicyProperties;
import com.sabya.ratelimiter.adapter.store.InMemoryRateLimitStore;
import com.sabya.ratelimiter.adapter.store.RecentlyRejectedCacheStore;
import com.sabya.ratelimiter.adapter.store.RedisRateLimitStore;
import com.sabya.ratelimiter.adapter.web.RateLimitFilter;
import com.sabya.ratelimiter.application.port.KeyResolver;
import com.sabya.ratelimiter.application.port.PolicyConfig;
import com.sabya.ratelimiter.application.port.PolicyResolver;
import com.sabya.ratelimiter.application.port.RateLimitStore;
import com.sabya.ratelimiter.application.RateLimitService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.List;


@Configuration
@EnableConfigurationProperties(RateLimitPolicyProperties.class)
public class RateLimiterConfig {

    @Bean
    public KeyResolver keyResolver() {
        return new CompositeKeyResolver(List.of(
                new ApiKeyKeyResolver(),
                new IpKeyResolver()
        ));
    }

    @Bean
    public PolicyResolver policyResolver(RateLimitPolicyProperties properties) {
        return new PathPolicyResolver(properties);
    }

    @Bean
    public PolicyConfig policyConfig(RateLimitPolicyProperties properties) {
        return new PropertiesPolicyConfig(properties);
    }

    @Bean
    public RateLimitStore rateLimitStore(RateLimitPolicyProperties properties,
                                         @Autowired(required = false) RedisTemplate<String, String> rateLimitRedisTemplate) {
        RateLimitStore delegate = "redis".equalsIgnoreCase(properties.getStoreType()) && rateLimitRedisTemplate != null
                ? new RedisRateLimitStore(rateLimitRedisTemplate)
                : new InMemoryRateLimitStore();
        if (properties.isRecentlyRejectedCacheEnabled()) {
            return new RecentlyRejectedCacheStore(delegate, properties.getRecentlyRejectedCacheMaxSize());
        }
        return delegate;
    }

    @Bean
    public RateLimitService rateLimitService(KeyResolver keyResolver, PolicyResolver policyResolver,
                                             PolicyConfig policyConfig, RateLimitStore rateLimitStore) {
        return new RateLimitService(keyResolver, policyResolver, policyConfig, rateLimitStore);
    }

    @Bean
    public FilterRegistrationBean<RateLimitFilter> rateLimitFilter(RateLimitService rateLimitService) {
        FilterRegistrationBean<RateLimitFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new RateLimitFilter(rateLimitService));
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
