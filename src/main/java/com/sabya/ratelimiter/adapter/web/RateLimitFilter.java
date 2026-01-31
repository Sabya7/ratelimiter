package com.sabya.ratelimiter.adapter.web;

import com.sabya.ratelimiter.application.RateLimitDecision;
import com.sabya.ratelimiter.application.RateLimitService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;


public class RateLimitFilter extends OncePerRequestFilter implements Ordered {

    private final RateLimitService rateLimitService;

    public RateLimitFilter(RateLimitService rateLimitService) {
        this.rateLimitService = rateLimitService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        RateLimitDecision decision;
        try {
            decision = rateLimitService.check(request);
        } catch (Exception e) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
            return;
        }

        if (!decision.allow()) {
            response.setStatus(429);
            response.setContentType("application/json;charset=UTF-8");
            ResponseHeaderBuilder.setHeaders(response, decision.result(), decision.policyId());
            response.getWriter().write("{\"type\":\"https://abcd\","
                    + "\"title\":\"Too Many Requests\",\"status\":429,\"violated-policies\":[\"" + decision.policyId().value() + "\"]}");
            return;
        }

        ResponseHeaderBuilder.setHeaders(response, decision.result(), decision.policyId());
        filterChain.doFilter(request, response);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
