package com.sabya.ratelimiter.application;

import com.sabya.ratelimiter.application.port.KeyResolver;
import com.sabya.ratelimiter.application.port.PolicyConfig;
import com.sabya.ratelimiter.application.port.PolicyResolver;
import com.sabya.ratelimiter.application.port.RateLimitStore;
import com.sabya.ratelimiter.domain.AlgorithmType;
import com.sabya.ratelimiter.domain.ConsumeResult;
import com.sabya.ratelimiter.domain.LimitKey;
import com.sabya.ratelimiter.domain.Policy;
import com.sabya.ratelimiter.domain.PolicyId;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class RateLimitServiceTest {

    private static final PolicyId DEFAULT_POLICY_ID = PolicyId.of("default");
    private static final Policy POLICY = Policy.of(DEFAULT_POLICY_ID, 100L, 60L, AlgorithmType.SLIDING_WINDOW);
    private static final LimitKey KEY = LimitKey.of("rl:ip:1.2.3.4");

    @Mock
    private KeyResolver keyResolver;
    @Mock
    private PolicyResolver policyResolver;
    @Mock
    private PolicyConfig policyConfig;
    @Mock
    private RateLimitStore rateLimitStore;
    @Mock
    private HttpServletRequest request;

    private RateLimitService service;

    @BeforeEach
    void setUp() {
        service = new RateLimitService(keyResolver, policyResolver, policyConfig, rateLimitStore);
        given(keyResolver.resolve(request)).willReturn(KEY);
        given(policyResolver.resolvePolicyId(request)).willReturn(DEFAULT_POLICY_ID);
        given(policyConfig.getPolicy(DEFAULT_POLICY_ID)).willReturn(Optional.of(POLICY));
    }

    @Test
    void check_whenStoreReturnsAllowed_returnsAllowDecision() {
        ConsumeResult allowedResult = ConsumeResult.allow(100L, 99L, 1234567890L, 60L);
        given(rateLimitStore.consume(KEY, POLICY)).willReturn(allowedResult);

        RateLimitDecision decision = service.check(request);

        assertThat(decision.allow()).isTrue();
        assertThat(decision.result()).isSameAs(allowedResult);
        assertThat(decision.policyId()).isEqualTo(DEFAULT_POLICY_ID);
    }

    @Test
    void check_whenStoreReturnsDenied_returnsDenyDecision() {
        ConsumeResult deniedResult = ConsumeResult.deny(100L, 1234567890L, 45L);
        given(rateLimitStore.consume(KEY, POLICY)).willReturn(deniedResult);

        RateLimitDecision decision = service.check(request);

        assertThat(decision.allow()).isFalse();
        assertThat(decision.result()).isSameAs(deniedResult);
        assertThat(decision.policyId()).isEqualTo(DEFAULT_POLICY_ID);
    }
}
