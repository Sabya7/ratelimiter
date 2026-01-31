package com.sabya.ratelimiter.adapter.key;

import com.sabya.ratelimiter.application.port.KeyResolver;
import com.sabya.ratelimiter.domain.LimitKey;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

public class CompositeKeyResolver implements KeyResolver {

    private final List<KeyResolver> resolvers;

    public CompositeKeyResolver(List<KeyResolver> resolvers) {
        this.resolvers = resolvers;
    }

    @Override
    public LimitKey resolve(HttpServletRequest request) {
        for (KeyResolver resolver : resolvers) {
            try {
                return resolver.resolve(request);
            } catch (IllegalArgumentException ignored) {

            }
        }
        throw new IllegalArgumentException("No key could be resolved from request");
    }
}
