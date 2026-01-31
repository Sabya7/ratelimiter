package com.sabya.ratelimiter.adapter.policy;

import com.sabya.ratelimiter.domain.PolicyId;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class PathPolicyResolverTest {

    @Mock
    private HttpServletRequest request;

    private RateLimitPolicyProperties properties;
    private PathPolicyResolver resolver;

    @BeforeEach
    void setUp() {
        properties = new RateLimitPolicyProperties();
        Map<String, String> mappings = new LinkedHashMap<>();
        mappings.put("/api/login", "auth");
        mappings.put("/api/auth", "auth");
        properties.setPathPolicyMappings(mappings);
        resolver = new PathPolicyResolver(properties);
    }

    @Test
    void resolvePolicyId_whenPathMatchesLogin_returnsAuth() {
        given(request.getRequestURI()).willReturn("/api/login");

        PolicyId policyId = resolver.resolvePolicyId(request);

        assertThat(policyId.value()).isEqualTo("auth");
    }

    @Test
    void resolvePolicyId_whenPathMatchesAuthPrefix_returnsAuth() {
        given(request.getRequestURI()).willReturn("/api/auth/foo");

        PolicyId policyId = resolver.resolvePolicyId(request);

        assertThat(policyId.value()).isEqualTo("auth");
    }

    @Test
    void resolvePolicyId_whenPathDoesNotMatch_returnsDefault() {
        given(request.getRequestURI()).willReturn("/api/hello");

        PolicyId policyId = resolver.resolvePolicyId(request);

        assertThat(policyId.value()).isEqualTo("default");
    }
}
