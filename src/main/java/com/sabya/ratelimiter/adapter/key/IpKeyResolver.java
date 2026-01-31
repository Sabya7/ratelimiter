package com.sabya.ratelimiter.adapter.key;

import com.sabya.ratelimiter.application.port.KeyResolver;
import com.sabya.ratelimiter.domain.LimitKey;
import jakarta.servlet.http.HttpServletRequest;


public class IpKeyResolver implements KeyResolver {

    @Override
    public LimitKey resolve(HttpServletRequest request) {
        String ip = request.getRemoteAddr();
        if (ip == null || ip.isBlank()) {
            ip = "unknown";
        }
        return LimitKey.of("rl:ip:" + ip);
    }
}
