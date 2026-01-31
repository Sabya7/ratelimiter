package com.sabya.ratelimiter.adapter.store;

import com.sabya.ratelimiter.domain.AlgorithmType;
import com.sabya.ratelimiter.domain.ConsumeResult;
import com.sabya.ratelimiter.domain.LimitKey;
import com.sabya.ratelimiter.application.port.RateLimitStore;
import com.sabya.ratelimiter.domain.Policy;
import com.sabya.ratelimiter.domain.PolicyId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class RecentlyRejectedCacheStoreTest {

    private static final PolicyId POLICY_ID = PolicyId.of("default");
    private static final Policy POLICY = Policy.of(POLICY_ID, 2L, 60L, AlgorithmType.SLIDING_WINDOW);
    private static final LimitKey KEY = LimitKey.of("rl:ip:1.2.3.4");

    @Mock
    private RateLimitStore delegate;

    private RecentlyRejectedCacheStore store;

    @BeforeEach
    void setUp() {
        store = new RecentlyRejectedCacheStore(delegate, 10_000);
    }

    @Test
    void whenDelegateAllows_returnsAllowAndDoesNotCache() {
        ConsumeResult allowed = ConsumeResult.allow(2L, 1L, 1234567890L, 60L);
        given(delegate.consume(KEY, POLICY)).willReturn(allowed);

        ConsumeResult result = store.consume(KEY, POLICY);

        assertThat(result.allowed()).isTrue();
    }

    @Test
    void whenDelegateDenies_thenSameKeyReturnsDenyFromCacheWithoutCallingDelegate() {
        ConsumeResult denied = ConsumeResult.deny(2L, 1234567890L, 45L);
        given(delegate.consume(KEY, POLICY)).willReturn(denied);

        store.consume(KEY, POLICY);
        ConsumeResult result2 = store.consume(KEY, POLICY);

        assertThat(result2.allowed()).isFalse();
        assertThat(result2.resetInSeconds()).isEqualTo(45L);
        verify(delegate, times(1)).consume(KEY, POLICY);
    }
}
