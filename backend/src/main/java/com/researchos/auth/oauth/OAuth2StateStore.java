package com.researchos.auth.oauth;

import com.researchos.common.util.JsonUtils;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;

/**
 * OAuth2 一次性 state 存储：绑定提供方、场景与发起用户，使用后立即删除，防止重放。
 */
@Component
public class OAuth2StateStore {

    private static final String STATE_PREFIX = "oauth2:state:";

    private final StringRedisTemplate redisTemplate;
    private final OAuth2Properties properties;

    public OAuth2StateStore(StringRedisTemplate redisTemplate, OAuth2Properties properties) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
    }

    public void saveState(String state, Map<String, Object> payload) {
        redisTemplate.opsForValue().set(STATE_PREFIX + state, JsonUtils.toJson(payload),
                Duration.ofSeconds(properties.getStateTtlSeconds()));
    }

    public Map<String, Object> peekState(String state) {
        if (state == null || state.isBlank()) {
            return null;
        }
        return parse(redisTemplate.opsForValue().get(STATE_PREFIX + state));
    }

    public Map<String, Object> consumeState(String state) {
        if (state == null || state.isBlank()) {
            return null;
        }
        String key = STATE_PREFIX + state;
        String json = redisTemplate.opsForValue().get(key);
        if (json == null) {
            return null;
        }
        redisTemplate.delete(key);
        return parse(json);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        Object parsed = JsonUtils.fromJson(json, Object.class);
        return parsed instanceof Map<?, ?> ? (Map<String, Object>) parsed : null;
    }
}
