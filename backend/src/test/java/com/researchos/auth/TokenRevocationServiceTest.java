package com.researchos.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 用户级令牌吊销的单元测试。
 * 回归点：JWT 的 iat 精度为秒，吊销记录也是秒；同一秒内的新登录令牌必须放行，
 * 否则「重置密码 / 重新启用账号后立即登录」会拿到一个立刻失效的令牌。
 */
@ExtendWith(MockitoExtension.class)
class TokenRevocationServiceTest {

    private static final long USER_ID = 33L;
    private static final String KEY = "auth:revoked-at:" + USER_ID;
    private static final long TTL_SECONDS = 7200L;

    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private JwtProvider jwtProvider;

    private TokenRevocationService service;

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        service = new TokenRevocationService(redisTemplate, jwtProvider);
    }

    @Test
    void isRevoked_shouldReleaseTokenIssuedInSameSecond() {
        long now = Instant.now().getEpochSecond();
        when(valueOperations.get(KEY)).thenReturn(String.valueOf(now));

        assertThat(service.isRevoked(USER_ID, Instant.ofEpochSecond(now))).isFalse();
    }

    @Test
    void isRevoked_shouldRejectTokenIssuedBeforeRevocation() {
        long now = Instant.now().getEpochSecond();
        when(valueOperations.get(KEY)).thenReturn(String.valueOf(now));

        assertThat(service.isRevoked(USER_ID, Instant.ofEpochSecond(now - 1))).isTrue();
    }

    @Test
    void isRevoked_shouldPassWhenNoRecord() {
        when(valueOperations.get(KEY)).thenReturn(null);

        assertThat(service.isRevoked(USER_ID, Instant.now())).isFalse();
    }

    @Test
    void isRevoked_shouldDegradeWhenRedisUnavailable() {
        when(valueOperations.get(KEY)).thenThrow(new IllegalStateException("redis down"));

        assertThat(service.isRevoked(USER_ID, Instant.now())).isFalse();
    }

    @Test
    void revoke_shouldWriteTimestampWithAccessTtlBuffer() {
        when(jwtProvider.accessTtlSeconds()).thenReturn(TTL_SECONDS);

        service.revoke(USER_ID);

        verify(valueOperations).set(eq(KEY), anyString(), eq(Duration.ofSeconds(TTL_SECONDS + 300)));
    }

    @Test
    void revoke_shouldIgnoreNullUser() {
        service.revoke(null);

        verify(redisTemplate, never()).opsForValue();
        assertThat(service.isRevoked(USER_ID, Instant.now())).isFalse();
    }
}
