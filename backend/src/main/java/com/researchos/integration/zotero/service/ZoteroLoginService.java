package com.researchos.integration.zotero.service;

import com.researchos.auth.AuthService;
import com.researchos.auth.LoginCodeStore;
import com.researchos.auth.LoginIdentityService;
import com.researchos.auth.dto.AuthResponse;
import com.researchos.auth.dto.LoginIdentitiesResponse;
import com.researchos.auth.dto.LoginIdentityResponse;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.integration.zotero.auth.ZoteroOAuthService;
import com.researchos.integration.zotero.client.ZoteroWebApiClient;
import com.researchos.integration.zotero.config.ZoteroProperties;
import com.researchos.integration.zotero.dto.ZoteroAuthorizeResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

/**
 * Zotero 登录与身份绑定：登录仅解决身份认证，不授予文献库读取权限；
 * 首次 Zotero 登录自动创建无邮箱无密码的 ResearchOS 账号，后续可在安全设置中补设邮箱与密码。
 */
@Service
public class ZoteroLoginService {

    private static final Logger log = LoggerFactory.getLogger(ZoteroLoginService.class);
    private static final String PROVIDER = LoginIdentityService.PROVIDER_ZOTERO;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ZoteroOAuthService oauthService;
    private final ZoteroConnectionService connectionService;
    private final LoginIdentityService loginIdentityService;
    private final LoginCodeStore loginCodeStore;
    private final AuthService authService;
    private final ZoteroProperties properties;

    public ZoteroLoginService(ZoteroOAuthService oauthService, ZoteroConnectionService connectionService,
                              LoginIdentityService loginIdentityService, LoginCodeStore loginCodeStore,
                              AuthService authService, ZoteroProperties properties) {
        this.oauthService = oauthService;
        this.connectionService = connectionService;
        this.loginIdentityService = loginIdentityService;
        this.loginCodeStore = loginCodeStore;
        this.authService = authService;
        this.properties = properties;
    }

    /** 发起「使用 Zotero 登录」（匿名） */
    public ZoteroAuthorizeResponse authorizeLogin() {
        return oauthService.begin(ZoteroOAuthService.SCENE_LOGIN, null, null);
    }

    /** 已登录用户绑定 Zotero 登录身份 */
    public ZoteroAuthorizeResponse authorizeBind(Long userId) {
        loginIdentityService.requireActiveUser(userId);
        return oauthService.begin(ZoteroOAuthService.SCENE_BIND, userId, null);
    }

    /** 统一回调处理：按场景完成登录、绑定或文献库连接，返回前端跳转地址（错误也以跳转方式携带可读信息） */
    public String handleCallback(String state, String oauthToken, String oauthVerifier) {
        String resolvedState = oauthService.resolveState(state, oauthToken);
        String scene = oauthService.peekScene(resolvedState);
        try {
            ZoteroOAuthService.CallbackOutcome outcome =
                    oauthService.complete(resolvedState, oauthToken, oauthVerifier);
            return switch (outcome.scene()) {
                case ZoteroOAuthService.SCENE_LOGIN -> completeLogin(outcome);
                case ZoteroOAuthService.SCENE_BIND -> completeBind(outcome);
                case ZoteroOAuthService.SCENE_CONNECT -> completeConnect(outcome);
                default -> throw new BusinessException(ResultCode.ZOTERO_AUTH_FAILED, "未知的 Zotero 授权场景");
            };
        } catch (BusinessException ex) {
            return errorRedirect(scene, ex.getMessage());
        } catch (RuntimeException ex) {
            log.warn("Zotero 回调处理异常 scene={} cause={}", scene, ex.getClass().getSimpleName());
            return errorRedirect(scene, "Zotero 授权失败，请稍后重试");
        }
    }

    /** 一次性登录码换取 ResearchOS 令牌（复用现有 JWT 与刷新令牌机制） */
    public AuthResponse exchangeLoginCode(String code) {
        Long userId = loginCodeStore.consumeCode(code);
        if (userId == null) {
            throw new BusinessException(ResultCode.ZOTERO_AUTH_FAILED, "登录授权已失效，请重新使用 Zotero 登录");
        }
        return authService.issueTokensForUser(userId);
    }

    /** 当前用户的 Zotero 登录身份概览（保留 Zotero 专属接口兼容既有前端与自检） */
    public LoginIdentitiesResponse identities(Long userId) {
        LoginIdentitiesResponse all = loginIdentityService.list(userId);
        List<LoginIdentityResponse> zoteroIdentities = all.identities().stream()
                .filter(identity -> PROVIDER.equals(identity.provider()))
                .toList();
        return new LoginIdentitiesResponse(zoteroIdentities, all.hasPassword(), all.hasEmail());
    }

    /** 解绑 Zotero 登录身份：必须保留至少一种其他可用登录方式 */
    public void unbind(Long userId) {
        loginIdentityService.unbind(userId, PROVIDER);
    }

    private String completeLogin(ZoteroOAuthService.CallbackOutcome outcome) {
        ZoteroWebApiClient.ZoteroKeyInfo info = outcome.keyInfo();
        Long userId = loginIdentityService.loginWithIdentity(PROVIDER, info.userId(), info.username(),
                null, displayNameOf(info));
        String code = randomCode();
        loginCodeStore.saveCode(code, userId);
        return frontendBase() + "/auth/zotero/callback?code=" + code;
    }

    private String completeBind(ZoteroOAuthService.CallbackOutcome outcome) {
        Long userId = outcome.userId();
        if (userId == null) {
            throw new BusinessException(ResultCode.AUTH_REQUIRED, "请先登录后再绑定 Zotero");
        }
        ZoteroWebApiClient.ZoteroKeyInfo info = outcome.keyInfo();
        loginIdentityService.bindIdentity(userId, PROVIDER, info.userId(), info.username());
        return frontendBase() + "/settings/security?zotero=bound";
    }

    private String completeConnect(ZoteroOAuthService.CallbackOutcome outcome) {
        Long userId = outcome.userId();
        if (userId == null) {
            throw new BusinessException(ResultCode.AUTH_REQUIRED, "请先登录后再连接 Zotero");
        }
        loginIdentityService.requireActiveUser(userId);
        connectionService.saveOAuthConnection(userId, outcome.keyInfo(),
                outcome.accessToken(), outcome.accessSecret());
        return frontendBase() + "/settings/security?zotero=connected";
    }

    private String errorRedirect(String scene, String message) {
        String base = frontendBase();
        String encoded = URLEncoder.encode(
                message == null || message.isBlank() ? "Zotero 授权失败，请重试" : message,
                StandardCharsets.UTF_8);
        if (ZoteroOAuthService.SCENE_LOGIN.equals(scene)) {
            return base + "/auth/login?zotero=error&message=" + encoded;
        }
        return base + "/settings/security?zotero=error&message=" + encoded;
    }

    private static String displayNameOf(ZoteroWebApiClient.ZoteroKeyInfo info) {
        String username = info.username() == null ? "" : info.username().trim();
        String base = username.isEmpty() ? "Zotero 用户 " + info.userId() : username;
        return base.length() > 64 ? base.substring(0, 64) : base;
    }

    private static String randomCode() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String frontendBase() {
        String base = properties.getFrontendBaseUrl() == null ? "" : properties.getFrontendBaseUrl().trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }
}
