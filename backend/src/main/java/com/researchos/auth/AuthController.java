package com.researchos.auth;

import com.researchos.auth.dto.AuthResponse;
import com.researchos.auth.dto.EmailCodeLoginRequest;
import com.researchos.auth.dto.EmailCodeSendRequest;
import com.researchos.auth.dto.EmailCodeSendResponse;
import com.researchos.auth.dto.ForgotPasswordRequest;
import com.researchos.auth.dto.ForgotPasswordResponse;
import com.researchos.auth.dto.LoginIdentitiesResponse;
import com.researchos.auth.dto.LoginRequest;
import com.researchos.auth.dto.LogoutRequest;
import com.researchos.auth.dto.RefreshRequest;
import com.researchos.auth.dto.RegisterRequest;
import com.researchos.auth.dto.ResetPasswordRequest;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.ratelimit.RateLimiter;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.RequestIps;
import com.researchos.integration.zotero.dto.ZoteroAuthorizeResponse;
import com.researchos.integration.zotero.dto.ZoteroExchangeRequest;
import com.researchos.integration.zotero.service.ZoteroLoginService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * 认证接口。全部为匿名可访问（SecurityConfig 中放开 /api/v1/auth/**）。
 * 登录与注册按 IP 限流，避免口令爆破；Zotero 绑定/解绑接口需登录（手动校验主体）。
 */
@Tag(name = "认证")
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final PasswordResetService passwordResetService;
    private final EmailLoginService emailLoginService;
    private final LoginIdentityService loginIdentityService;
    private final RateLimiter rateLimiter;
    private final ZoteroLoginService zoteroLoginService;

    public AuthController(AuthService authService, PasswordResetService passwordResetService,
                          EmailLoginService emailLoginService, LoginIdentityService loginIdentityService,
                          RateLimiter rateLimiter, ZoteroLoginService zoteroLoginService) {
        this.authService = authService;
        this.passwordResetService = passwordResetService;
        this.emailLoginService = emailLoginService;
        this.loginIdentityService = loginIdentityService;
        this.rateLimiter = rateLimiter;
        this.zoteroLoginService = zoteroLoginService;
    }

    @Operation(summary = "注册并自动登录")
    @WebLog
    @PostMapping("/register")
    public Result<AuthResponse> register(@Valid @RequestBody RegisterRequest request,
                                         HttpServletRequest httpRequest) {
        rateLimiter.check("rate:register:" + RequestIps.of(httpRequest), 10, Duration.ofMinutes(1));
        return Result.success(authService.register(request));
    }

    @Operation(summary = "登录")
    @WebLog
    @PostMapping("/login")
    public Result<AuthResponse> login(@Valid @RequestBody LoginRequest request,
                                      HttpServletRequest httpRequest) {
        rateLimiter.check("rate:login:" + RequestIps.of(httpRequest), 30, Duration.ofMinutes(1));
        return Result.success(authService.login(request));
    }

    @Operation(summary = "刷新令牌")
    @WebLog
    @PostMapping("/refresh")
    public Result<AuthResponse> refresh(@Valid @RequestBody RefreshRequest request) {
        return Result.success(authService.refresh(request.refreshToken()));
    }

    @Operation(summary = "登出")
    @WebLog
    @PostMapping("/logout")
    public Result<Void> logout(@RequestHeader(value = "Authorization", required = false) String authorization,
                               @RequestBody(required = false) LogoutRequest request) {
        String refreshToken = request == null ? null : request.refreshToken();
        authService.logout(authorization, refreshToken);
        return Result.success();
    }

    @Operation(summary = "申请找回密码验证码")
    @WebLog
    @PostMapping("/password/forgot")
    public Result<ForgotPasswordResponse> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request,
                                                         HttpServletRequest httpRequest) {
        rateLimiter.check("rate:forgot:" + RequestIps.of(httpRequest), 10, Duration.ofMinutes(1));
        return Result.success(passwordResetService.request(request));
    }

    @Operation(summary = "使用验证码重置密码")
    @WebLog
    @PostMapping("/password/reset")
    public Result<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest request,
                                      HttpServletRequest httpRequest) {
        rateLimiter.check("rate:reset:" + RequestIps.of(httpRequest), 10, Duration.ofMinutes(1));
        passwordResetService.reset(request);
        return Result.success();
    }

    @Operation(summary = "申请邮箱登录验证码")
    @WebLog
    @PostMapping("/email-code/send")
    public Result<EmailCodeSendResponse> sendEmailLoginCode(@Valid @RequestBody EmailCodeSendRequest request,
                                                            HttpServletRequest httpRequest) {
        rateLimiter.check("rate:email-code-send:" + RequestIps.of(httpRequest), 10, Duration.ofMinutes(1));
        return Result.success(emailLoginService.request(request.email()));
    }

    @Operation(summary = "邮箱验证码登录（未注册邮箱自动建号）")
    @WebLog
    @PostMapping("/email-code/login")
    public Result<AuthResponse> emailCodeLogin(@Valid @RequestBody EmailCodeLoginRequest request,
                                               HttpServletRequest httpRequest) {
        rateLimiter.check("rate:email-code-login:" + RequestIps.of(httpRequest), 20, Duration.ofMinutes(1));
        return Result.success(emailLoginService.login(request.email(), request.code()));
    }

    @Operation(summary = "当前用户全部第三方登录身份")
    @WebLog
    @GetMapping("/identities")
    public Result<LoginIdentitiesResponse> identities(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(loginIdentityService.list(requireUserId(principal)));
    }

    @Operation(summary = "解绑指定第三方登录身份（保留至少一种登录方式）")
    @WebLog
    @DeleteMapping("/identities/{provider}")
    public Result<Void> unbindIdentity(@PathVariable String provider,
                                       @AuthenticationPrincipal AuthPrincipal principal) {
        loginIdentityService.unbind(requireUserId(principal), provider);
        return Result.success();
    }

    @Operation(summary = "发起 Zotero 登录（返回 Zotero 授权地址）")
    @WebLog
    @GetMapping("/zotero/authorize")
    public Result<ZoteroAuthorizeResponse> zoteroAuthorize(HttpServletRequest httpRequest) {
        rateLimiter.check("rate:zotero-authorize:" + RequestIps.of(httpRequest), 20, Duration.ofMinutes(1));
        return Result.success(zoteroLoginService.authorizeLogin());
    }

    @Operation(summary = "Zotero 登录一次性换取 ResearchOS 令牌")
    @WebLog
    @PostMapping("/zotero/exchange")
    public Result<AuthResponse> zoteroExchange(@Valid @RequestBody ZoteroExchangeRequest request,
                                               HttpServletRequest httpRequest) {
        rateLimiter.check("rate:zotero-exchange:" + RequestIps.of(httpRequest), 20, Duration.ofMinutes(1));
        return Result.success(zoteroLoginService.exchangeLoginCode(request.code()));
    }

    @Operation(summary = "发起绑定 Zotero 登录身份")
    @WebLog
    @PostMapping("/zotero/bind")
    public Result<ZoteroAuthorizeResponse> zoteroBind(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(zoteroLoginService.authorizeBind(requireUserId(principal)));
    }

    @Operation(summary = "解绑 Zotero 登录身份")
    @WebLog
    @DeleteMapping("/zotero/bind")
    public Result<Void> zoteroUnbind(@AuthenticationPrincipal AuthPrincipal principal) {
        zoteroLoginService.unbind(requireUserId(principal));
        return Result.success();
    }

    @Operation(summary = "当前用户已绑定的 Zotero 登录身份")
    @WebLog
    @GetMapping("/zotero/identities")
    public Result<LoginIdentitiesResponse> zoteroIdentities(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(zoteroLoginService.identities(requireUserId(principal)));
    }

    /** /api/v1/auth/** 匿名可访问，绑定类接口在此显式要求登录主体 */
    private Long requireUserId(AuthPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw new BusinessException(ResultCode.AUTH_REQUIRED);
        }
        return principal.userId();
    }
}
