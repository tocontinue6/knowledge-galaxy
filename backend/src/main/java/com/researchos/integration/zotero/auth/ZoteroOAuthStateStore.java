package com.researchos.integration.zotero.auth;

import com.researchos.common.util.JsonUtils;
import com.researchos.integration.zotero.config.ZoteroProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;

/**
 * Zotero OAuth 一次性状态存储：state 绑定场景与临时凭证，使用后立即删除。
 * Zotero 应用回调地址固定不携带 state，因此额外保存 requestToken → state 映射用于回调定位。
 */
@Component
public class ZoteroOAuthStateStore {

    private static final String STATE_PREFIX = "zotero:oauth:state:";
    private static final String REQUEST_TOKEN_PREFIX = "zotero:oauth:rt:";

    private final StringRedisTemplate redisTemplate;
    private final ZoteroProperties properties;

    public ZoteroOAuthStateStore(StringRedisTemplate redisTemplate, ZoteroProperties properties) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
    }

    public void saveState(String state, Map<String, Object> payload) {
        redisTemplate.opsForValue().set(STATE_PREFIX + state, JsonUtils.toJson(payload),
                Duration.ofSeconds(properties.getOauthStateTtlSeconds()));
    }

    /** 记录临时请求令牌对应的 state，回调不带 state 时通过 oauth_token 反查 */
    public void saveRequestToken(String requestToken, String state) {
        redisTemplate.opsForValue().set(REQUEST_TOKEN_PREFIX + requestToken, state,
                Duration.ofSeconds(properties.getOauthStateTtlSeconds()));
    }

    public String resolveStateByRequestToken(String requestToken) {
        if (requestToken == null || requestToken.isBlank()) {
            return null;
        }
        return redisTemplate.opsForValue().get(REQUEST_TOKEN_PREFIX + requestToken);
    }

    /** 读取状态但不删除，用于回调失败时判断应跳回哪个前端页面 */
    public Map<String, Object> peekState(String state) {
        if (state == null || state.isBlank()) {
            return null;
        }
        String json = redisTemplate.opsForValue().get(STATE_PREFIX + state);
        return parse(json);
    }

    /** 读取并立即删除状态，保证一次性使用；同时清理 requestToken 映射 */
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
        Map<String, Object> payload = parse(json);
        if (payload != null) {
            Object requestToken = payload.get("requestToken");
            if (requestToken != null && !String.valueOf(requestToken).isBlank()) {
                redisTemplate.delete(REQUEST_TOKEN_PREFIX + requestToken);
            }
        }
        return payload;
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
