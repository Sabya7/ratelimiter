package com.sabya.ratelimiter.application.port;

import com.sabya.ratelimiter.domain.LimitKey;
import jakarta.servlet.http.HttpServletRequest;

@FunctionalInterface
public interface KeyResolver {

    LimitKey resolve(HttpServletRequest request);
}
