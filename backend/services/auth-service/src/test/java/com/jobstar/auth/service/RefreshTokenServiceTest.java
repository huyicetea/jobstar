package com.jobstar.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

    private static final Duration TTL = Duration.ofDays(7);

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> values;

    private RefreshTokenService service;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(values);
        service = new RefreshTokenService(redis, TTL);
    }

    @Test
    void issueStoresUserIdUnderHashedKeyWithTtl() {
        UUID userId = UUID.randomUUID();

        String token = service.issue(userId);

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(values).set(key.capture(), eq(userId.toString()), eq(TTL));
        assertThat(key.getValue()).startsWith("auth:refresh:").doesNotContain(token);
        assertThat(key.getValue()).isEqualTo(RefreshTokenService.keyFor(token));
    }

    @Test
    void issuedTokensAreUniqueAndUrlSafe() {
        UUID userId = UUID.randomUUID();

        String first = service.issue(userId);
        String second = service.issue(userId);

        assertThat(first).isNotEqualTo(second).matches("[A-Za-z0-9_-]{43}");
    }

    @Test
    void consumeReturnsUserIdAndDeletesAtomically() {
        UUID userId = UUID.randomUUID();
        when(values.getAndDelete(RefreshTokenService.keyFor("token"))).thenReturn(userId.toString());

        assertThat(service.consume("token")).contains(userId);
    }

    @Test
    void consumeUnknownTokenIsEmpty() {
        when(values.getAndDelete(anyString())).thenReturn(null);

        assertThat(service.consume("unknown")).isEmpty();
    }
}
