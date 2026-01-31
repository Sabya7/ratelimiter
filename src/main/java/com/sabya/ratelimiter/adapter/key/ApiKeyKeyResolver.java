package com.sabya.ratelimiter.adapter.key;

import com.sabya.ratelimiter.application.port.KeyResolver;
import com.sabya.ratelimiter.domain.LimitKey;
import jakarta.servlet.http.HttpServletRequest;


public class ApiKeyKeyResolver implements KeyResolver {

    public static final String HEADER = "X-API-Key";

    @Override
    public LimitKey resolve(HttpServletRequest request) {
        String apiKey = request.getHeader(HEADER);
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("Missing " + HEADER + " header");
        }
        return LimitKey.of("rl:key:" + apiKey.trim());
    }
}
