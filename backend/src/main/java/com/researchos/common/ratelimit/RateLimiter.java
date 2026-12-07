package com.researchos.common.ratelimit;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 轻量固定窗口限流（Redis INCR + EXPIRE）。
 * Redis 不可用时放行并告警，避免限流组件成为业务单点故障。
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    private final StringRedisTemplate redisTemplate;

    public RateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void check(String key, int limit, Duration window) {
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redisTemplate.expire(key, window);
            }
            if (count != null && count > limit) {
                throw new BusinessException(ResultCode.RATE_LIMITED);
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("限流组件不可用，已放行：{}", ex.getMessage());
        }
    }
}
