package com.researchos.auth;

import com.researchos.auth.dto.AuthResponse;
import com.researchos.auth.dto.ForgotPasswordRequest;
import com.researchos.auth.dto.ForgotPasswordResponse;
import com.researchos.auth.dto.LoginRequest;
import com.researchos.auth.dto.LogoutRequest;
import com.researchos.auth.dto.RefreshRequest;
import com.researchos.auth.dto.RegisterRequest;
import com.researchos.auth.dto.ResetPasswordRequest;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.ratelimit.RateLimiter;
import com.researchos.common.result.Result;
import com.researchos.common.util.RequestIps;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * 认证接口。全部为匿名可访问（SecurityConfig 中放开 /api/v1/auth/**）。
 * 登录与注册按 IP 限流，避免口令爆破。
 */
@Tag(name = "认证")
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final PasswordResetService passwordResetService;
    private final RateLimiter rateLimiter;

    public AuthController(AuthService authService, PasswordResetService passwordResetService,
                          RateLimiter rateLimiter) {
        this.authService = authService;
        this.passwordResetService = passwordResetService;
        this.rateLimiter = rateLimiter;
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
}
