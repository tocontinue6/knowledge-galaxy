package com.researchos.auth.oauth;

import com.researchos.auth.AuthService;
import com.researchos.auth.LoginCodeStore;
import com.researchos.auth.LoginIdentityService;
import com.researchos.auth.dto.AuthResponse;
import com.researchos.auth.oauth.dto.AuthProvidersResponse;
import com.researchos.auth.oauth.dto.OAuth2AuthorizeResponse;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.integration.zotero.config.ZoteroProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Google / GitHub OAuth2 登录与绑定编排：授权发起、回调完成与一次性登录码换取令牌。
 * 登录场景自动建号或按已验证邮箱复用账号；绑定场景要求已登录并把第三方身份挂到当前账号。
 */
@Service
public class OAuth2LoginService {

    private static final Logger log = LoggerFactory.getLogger(OAuth2LoginService.class);
    private static final String SCENE_LOGIN = "LOGIN";
    private static final String SCENE_BIND = "BIND";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final OAuth2Properties properties;
    private final OAuth2Client client;
    private final OAuth2StateStore stateStore;
    private final LoginIdentityService loginIdentityService;
    private final LoginCodeStore loginCodeStore;
    private final AuthService authService;
    private final ZoteroProperties zoteroProperties;

    public OAuth2LoginService(OAuth2Properties properties, OAuth2Client client,
                              OAuth2StateStore stateStore, LoginIdentityService loginIdentityService,
                              LoginCodeStore loginCodeStore, AuthService authService,
                              ZoteroProperties zoteroProperties) {
        this.properties = properties;
        this.client = client;
        this.stateStore = stateStore;
        this.loginIdentityService = loginIdentityService;
        this.loginCodeStore = loginCodeStore;
        this.authService = authService;
        this.zoteroProperties = zoteroProperties;
    }

    /** 登录方式可用性：第三方未配置时前端禁用对应按钮并提示 */
    public AuthProvidersResponse providers() {
        return new AuthProvidersResponse(true, true, zoteroProperties.oauthConfigured(),
                properties.getGoogle().isConfigured(), properties.getGithub().isConfigured());
    }

    /** 发起第三方登录（匿名） */
    public OAuth2AuthorizeResponse authorizeLogin(String providerName) {
        String providerKey = resolveProviderKey(providerName);
        OAuth2Properties.Provider provider = requireProvider(providerKey);
        return begin(providerKey, provider, SCENE_LOGIN, null);
    }

    /** 已登录用户绑定第三方登录身份 */
    public OAuth2AuthorizeResponse authorizeBind(String providerName, Long userId) {
        String providerKey = resolveProviderKey(providerName);
        loginIdentityService.requireActiveUser(userId);
        OAuth2Properties.Provider provider = requireProvider(providerKey);
        return begin(providerKey, provider, SCENE_BIND, userId);
    }

    /** 统一回调处理：按场景完成登录或绑定，返回前端跳转地址（错误也以跳转携带可读信息） */
    public String handleCallback(String providerName, String code, String state) {
        String providerKey = providerName == null ? "" : providerName.trim().toLowerCase();
        Map<String, Object> peeked = stateStore.peekState(state);
        String scene = peeked == null ? SCENE_LOGIN : stringValue(peeked.get("scene"), SCENE_LOGIN);
        try {
            if (!isSupported(providerKey)) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的第三方登录方式");
            }
            Map<String, Object> payload = stateStore.consumeState(state);
            if (payload == null) {
                throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED, "授权已过期或状态无效，请重新发起");
            }
            String savedProvider = stringValue(payload.get("provider"), null);
            if (savedProvider != null && !savedProvider.equalsIgnoreCase(providerKey)) {
                throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED, "授权来源与当前登录方式不匹配，请重新发起");
            }
            if (code == null || code.isBlank()) {
                throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED,
                        providerLabel(providerKey) + " 授权未完成，请重试");
            }
            OAuth2Properties.Provider provider = requireProvider(providerKey);
            OAuth2Client.OAuth2UserInfo userInfo = client.fetchUserInfo(providerKey, provider, code);
            if (SCENE_BIND.equals(scene)) {
                return completeBind(payload, providerKey, userInfo);
            }
            return completeLogin(providerKey, userInfo);
        } catch (BusinessException ex) {
            return errorRedirect(scene, ex.getMessage());
        } catch (RuntimeException ex) {
            log.warn("OAuth2 回调处理异常 provider={} scene={} cause={}",
                    providerKey, scene, ex.getClass().getSimpleName());
            return errorRedirect(scene, providerLabel(providerKey) + " 授权失败，请稍后重试");
        }
    }

    /** 一次性登录码换取 ResearchOS 令牌 */
    public AuthResponse exchangeLoginCode(String code) {
        Long userId = loginCodeStore.consumeCode(code);
        if (userId == null) {
            throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED, "登录授权已失效，请重新登录");
        }
        return authService.issueTokensForUser(userId);
    }

    private OAuth2AuthorizeResponse begin(String providerKey, OAuth2Properties.Provider provider,
                                          String scene, Long userId) {
        String state = randomToken();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("scene", scene);
        payload.put("provider", providerKey);
        if (userId != null) {
            payload.put("userId", userId);
        }
        stateStore.saveState(state, payload);
        return new OAuth2AuthorizeResponse(client.buildAuthorizeUrl(providerKey, provider, state), state);
    }

    private String completeLogin(String providerKey, OAuth2Client.OAuth2UserInfo userInfo) {
        Long userId = loginIdentityService.loginWithIdentity(providerKey.toUpperCase(),
                userInfo.providerUserId(), userInfo.username(), userInfo.email(), userInfo.displayName());
        String code = randomCode();
        loginCodeStore.saveCode(code, userId);
        return frontendBase() + "/auth/oauth/callback?code=" + code + "&provider=" + providerKey;
    }

    private String completeBind(Map<String, Object> payload, String providerKey,
                                OAuth2Client.OAuth2UserInfo userInfo) {
        Long userId = numberValue(payload.get("userId"));
        if (userId == null) {
            throw new BusinessException(ResultCode.AUTH_REQUIRED, "请先登录后再绑定第三方账号");
        }
        loginIdentityService.bindIdentity(userId, providerKey.toUpperCase(),
                userInfo.providerUserId(), userInfo.username());
        return frontendBase() + "/settings/security?oauth=bound&provider=" + providerKey;
    }

    private String errorRedirect(String scene, String message) {
        String encoded = URLEncoder.encode(
                message == null || message.isBlank() ? "第三方登录失败，请重试" : message,
                StandardCharsets.UTF_8);
        if (SCENE_BIND.equals(scene)) {
            return frontendBase() + "/settings/security?oauth=error&message=" + encoded;
        }
        return frontendBase() + "/auth/login?oauth=error&message=" + encoded;
    }

    private OAuth2Properties.Provider requireProvider(String providerKey) {
        OAuth2Properties.Provider provider = switch (providerKey) {
            case "google" -> properties.getGoogle();
            case "github" -> properties.getGithub();
            default -> throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的第三方登录方式");
        };
        if (!provider.isConfigured()) {
            throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED,
                    providerLabel(providerKey) + " 登录未配置，请先在服务端配置 " + envHint(providerKey));
        }
        return provider;
    }

    private static String resolveProviderKey(String providerName) {
        String key = providerName == null ? "" : providerName.trim().toLowerCase();
        if (!isSupported(key)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的第三方登录方式");
        }
        return key;
    }

    private static boolean isSupported(String providerKey) {
        return "google".equals(providerKey) || "github".equals(providerKey);
    }

    private static String providerLabel(String providerKey) {
        return switch (providerKey) {
            case "google" -> "Google";
            case "github" -> "GitHub";
            case "zotero" -> "Zotero";
            default -> providerKey;
        };
    }

    private static String envHint(String providerKey) {
        return "google".equals(providerKey)
                ? "GOOGLE_CLIENT_ID 与 GOOGLE_CLIENT_SECRET"
                : "GITHUB_CLIENT_ID 与 GITHUB_CLIENT_SECRET";
    }

    private String frontendBase() {
        String base = properties.getFrontendBaseUrl() == null ? "" : properties.getFrontendBaseUrl().trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    private static String randomToken() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String randomCode() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String stringValue(Object value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String text = String.valueOf(value);
        return text.isBlank() ? fallback : text;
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
}
