package com.researchos.integration.zotero.auth;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.integration.zotero.client.ZoteroWebApiClient;
import com.researchos.integration.zotero.config.ZoteroProperties;
import com.researchos.integration.zotero.dto.ZoteroAuthorizeResponse;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Zotero OAuth 1.0a 流程编排：发起授权（生成一次性 state 与临时凭证）与回调完成（校验状态并交换令牌）。
 * 登录、绑定、连接三个场景共用同一回调端点，通过 state 中的 scene 区分。
 * 注意：Zotero 应用回调地址固定，不携带 state；回调通过 oauth_token 反查 state。
 */
@Service
public class ZoteroOAuthService {

    public static final String SCENE_LOGIN = "LOGIN";
    public static final String SCENE_BIND = "BIND";
    public static final String SCENE_CONNECT = "CONNECT";

    private static final String APP_NAME = "ResearchOS";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ZoteroProperties properties;
    private final ZoteroWebApiClient webApiClient;
    private final ZoteroOAuthStateStore stateStore;

    public ZoteroOAuthService(ZoteroProperties properties, ZoteroWebApiClient webApiClient,
                              ZoteroOAuthStateStore stateStore) {
        this.properties = properties;
        this.webApiClient = webApiClient;
        this.stateStore = stateStore;
    }

    /** 发起授权：返回 Zotero 授权页地址；state 与临时凭证写入 Redis，有效期有限且一次性使用 */
    public ZoteroAuthorizeResponse begin(String scene, Long userId, Long reconnectId) {
        if (!properties.oauthConfigured()) {
            throw new BusinessException(ResultCode.ZOTERO_AUTH_FAILED,
                    "Zotero OAuth 应用凭证未配置，请先在服务端配置 ZOTERO_CLIENT_KEY 与 ZOTERO_CLIENT_SECRET");
        }
        String state = randomToken();
        // 回调地址必须与 Zotero 应用注册地址一致，不能追加 query 参数
        ZoteroWebApiClient.RequestToken requestToken = webApiClient.requestToken(properties.getOauthCallbackUrl());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("scene", scene);
        if (userId != null) {
            payload.put("userId", userId);
        }
        if (reconnectId != null) {
            payload.put("reconnectId", reconnectId);
        }
        payload.put("requestToken", requestToken.token());
        payload.put("requestSecret", requestToken.secret());
        stateStore.saveState(state, payload);
        stateStore.saveRequestToken(requestToken.token(), state);
        return new ZoteroAuthorizeResponse(buildAuthorizeUrl(requestToken.token(), scene), state);
    }

    /** 回调可能不携带 state：用临时请求令牌反查发起时保存的 state */
    public String resolveState(String state, String oauthToken) {
        if (state != null && !state.isBlank()) {
            return state;
        }
        return stateStore.resolveStateByRequestToken(oauthToken);
    }

    /** 回调完成：校验 state 与临时凭证，交换访问令牌并读取 Zotero 用户身份与权限 */
    public CallbackOutcome complete(String state, String oauthToken, String oauthVerifier) {
        Map<String, Object> payload = stateStore.consumeState(state);
        if (payload == null) {
            throw new BusinessException(ResultCode.ZOTERO_AUTH_FAILED, "授权已过期或状态无效，请重新发起");
        }
        String scene = stringValue(payload.get("scene"));
        String requestToken = stringValue(payload.get("requestToken"));
        String requestSecret = stringValue(payload.get("requestSecret"));
        if (oauthToken == null || !oauthToken.equals(requestToken)) {
            throw new BusinessException(ResultCode.ZOTERO_AUTH_FAILED, "授权响应与发起请求不匹配，请重新发起");
        }
        if (oauthVerifier == null || oauthVerifier.isBlank()) {
            throw new BusinessException(ResultCode.ZOTERO_AUTH_FAILED, "未完成 Zotero 授权，请重试");
        }
        ZoteroWebApiClient.AccessToken accessToken =
                webApiClient.exchangeAccessToken(requestToken, requestSecret, oauthVerifier);
        ZoteroWebApiClient.ZoteroKeyInfo keyInfo = resolveKeyInfo(accessToken, scene);
        Long userId = numberValue(payload.get("userId"));
        Long reconnectId = numberValue(payload.get("reconnectId"));
        return new CallbackOutcome(scene, userId, reconnectId, keyInfo,
                accessToken.token(), accessToken.secret());
    }

    /** 仅读取 state 对应场景，用于回调异常时选择前端跳转页面（不消费 state） */
    public String peekScene(String state) {
        Map<String, Object> payload = stateStore.peekState(state);
        if (payload == null) {
            return SCENE_LOGIN;
        }
        String scene = stringValue(payload.get("scene"));
        return scene == null || scene.isBlank() ? SCENE_LOGIN : scene;
    }

    /**
     * 读取 Zotero 用户信息：连接授权创建 API Key，需要查询权限范围；
     * identity=1 登录/绑定不创建 API Key，直接使用访问令牌响应中的 userID/username，
     * 避免额外访问 api.zotero.org 导致登录变慢或超时。
     */
    private ZoteroWebApiClient.ZoteroKeyInfo resolveKeyInfo(ZoteroWebApiClient.AccessToken accessToken,
                                                            String scene) {
        if (!SCENE_CONNECT.equals(scene) && accessToken.userId() != null && !accessToken.userId().isBlank()) {
            return new ZoteroWebApiClient.ZoteroKeyInfo(accessToken.userId(), accessToken.username(),
                    false, false, false, "identity");
        }
        try {
            return webApiClient.fetchCurrentKeyByApiKey(accessToken.secret());
        } catch (BusinessException ex) {
            if (accessToken.userId() != null && !accessToken.userId().isBlank()) {
                return new ZoteroWebApiClient.ZoteroKeyInfo(accessToken.userId(), accessToken.username(),
                        false, false, false, "identity");
            }
            throw ex;
        }
    }

    /** 按场景拼接授权页地址：登录/绑定仅请求身份（identity=1），连接请求只读文献库权限 */
    private String buildAuthorizeUrl(String requestToken, String scene) {
        StringBuilder url = new StringBuilder(trimTrailingSlash(properties.getOauthBaseUrl()))
                .append("/oauth/authorize?oauth_token=")
                .append(URLEncoder.encode(requestToken, StandardCharsets.UTF_8))
                .append("&name=")
                .append(URLEncoder.encode(APP_NAME, StandardCharsets.UTF_8));
        if (SCENE_CONNECT.equals(scene)) {
            url.append("&library_access=1&notes_access=1&write_access=0&all_groups=read");
        } else {
            url.append("&identity=1");
        }
        return url.toString();
    }

    private static String randomToken() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static Long numberValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.valueOf(text.trim());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    private static String trimTrailingSlash(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    /** OAuth 回调完成结果：携带场景、发起用户与 Zotero 身份凭证 */
    public record CallbackOutcome(
            String scene,
            Long userId,
            Long reconnectId,
            ZoteroWebApiClient.ZoteroKeyInfo keyInfo,
            String accessToken,
            String accessSecret
    ) {
    }
}
