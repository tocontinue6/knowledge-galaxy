package com.researchos.auth;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 第三方登录一次性换取码：短有效期（60 秒）、一次性消费，用于 OAuth 回调后安全换取 JWT。
 */
@Component
public class LoginCodeStore {

    private static final String PREFIX = "auth:login:code:";
    private static final long TTL_SECONDS = 60L;

    private final StringRedisTemplate redisTemplate;

    public LoginCodeStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void saveCode(String code, Long userId) {
        redisTemplate.opsForValue().set(PREFIX + code, String.valueOf(userId),
                Duration.ofSeconds(TTL_SECONDS));
    }

    public Long consumeCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String key = PREFIX + code;
        String value = redisTemplate.opsForValue().get(key);
        if (value == null) {
            return null;
        }
        redisTemplate.delete(key);
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
