package com.researchos.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * 用户级访问令牌吊销：记录"最后吊销时间"，访问令牌的签发时间不晚于该时间即视为失效。
 * 采用时间戳而不是逐令牌拉黑，管理员禁用/注销账号后可立即生效；重新启用后新签发的令牌不受影响。
 * Redis 不可用时降级为不拦截，避免整站不可用。
 */
@Component
public class TokenRevocationService {

    private static final Logger log = LoggerFactory.getLogger(TokenRevocationService.class);
    private static final String PREFIX = "auth:revoked-at:";
    /** 吊销记录的保留时间略长于访问令牌有效期，保证窗口内的旧令牌全部被覆盖 */
    private static final long TTL_BUFFER_SECONDS = 300;

    private final StringRedisTemplate redisTemplate;
    private final JwtProvider jwtProvider;

    public TokenRevocationService(StringRedisTemplate redisTemplate, JwtProvider jwtProvider) {
        this.redisTemplate = redisTemplate;
        this.jwtProvider = jwtProvider;
    }

    public void revoke(Long userId) {
        if (userId == null) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(PREFIX + userId,
                    String.valueOf(Instant.now().getEpochSecond()),
                    Duration.ofSeconds(jwtProvider.accessTtlSeconds() + TTL_BUFFER_SECONDS));
        } catch (RuntimeException ex) {
            log.warn("访问令牌吊销写入失败 userId={} cause={}", userId, ex.getMessage());
        }
    }

    public boolean isRevoked(Long userId, Instant issuedAt) {
        if (userId == null) {
            return false;
        }
        try {
            String value = redisTemplate.opsForValue().get(PREFIX + userId);
            if (value == null) {
                return false;
            }
            long revokedAt = Long.parseLong(value);
            // JWT 的 iat 精度为秒，与吊销时间同秒时无法区分先后：按未吊销处理，
            // 避免「重置密码/重新启用后立即登录」签发的新令牌被误判为失效（最多放宽 1 秒）
            return issuedAt == null || issuedAt.getEpochSecond() < revokedAt;
        } catch (RuntimeException ex) {
            // 解析失败或 Redis 不可用时按未吊销处理，保持与黑名单一致的降级策略
            log.warn("访问令牌吊销查询失败 userId={} cause={}", userId, ex.getMessage());
            return false;
        }
    }
}
