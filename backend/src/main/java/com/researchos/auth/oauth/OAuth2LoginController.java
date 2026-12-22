package com.researchos.auth.oauth;

import com.researchos.auth.AuthPrincipal;
import com.researchos.auth.dto.AuthResponse;
import com.researchos.auth.oauth.dto.AuthProvidersResponse;
import com.researchos.auth.oauth.dto.OAuth2AuthorizeResponse;
import com.researchos.auth.oauth.dto.OAuthExchangeRequest;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.ratelimit.RateLimiter;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.RequestIps;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Duration;

/**
 * 第三方 OAuth2（Google / GitHub）登录与绑定接口。
 * 回调端点匿名访问，内部校验一次性 state；绑定入口需登录（/api/v1/auth/** 匿名放行，显式校验主体）。
 */
@Tag(name = "认证")
@RestController
@RequestMapping("/api/v1/auth")
public class OAuth2LoginController {

    private final OAuth2LoginService oauth2LoginService;
    private final RateLimiter rateLimiter;

    public OAuth2LoginController(OAuth2LoginService oauth2LoginService, RateLimiter rateLimiter) {
        this.oauth2LoginService = oauth2LoginService;
        this.rateLimiter = rateLimiter;
    }

    @Operation(summary = "登录方式可用性")
    @WebLog
    @GetMapping("/providers")
    public Result<AuthProvidersResponse> providers() {
        return Result.success(oauth2LoginService.providers());
    }

    @Operation(summary = "发起第三方 OAuth2 登录（Google / GitHub）")
    @WebLog
    @GetMapping("/oauth/{provider}/authorize")
    public Result<OAuth2AuthorizeResponse> authorize(@PathVariable String provider,
                                                     HttpServletRequest httpRequest) {
        rateLimiter.check("rate:oauth-authorize:" + RequestIps.of(httpRequest), 20, Duration.ofMinutes(1));
        return Result.success(oauth2LoginService.authorizeLogin(provider));
    }

    @Operation(summary = "发起绑定第三方 OAuth2 登录身份")
    @WebLog
    @PostMapping("/oauth/{provider}/bind")
    public Result<OAuth2AuthorizeResponse> bind(@PathVariable String provider,
                                                @AuthenticationPrincipal AuthPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw new BusinessException(ResultCode.AUTH_REQUIRED);
        }
        return Result.success(oauth2LoginService.authorizeBind(provider, principal.userId()));
    }

    @Operation(summary = "第三方 OAuth2 回调（登录/绑定共用）")
    @GetMapping("/oauth/{provider}/callback")
    public ResponseEntity<Void> callback(@PathVariable String provider,
                                         @RequestParam(required = false) String code,
                                         @RequestParam(required = false) String state) {
        String redirectUrl = oauth2LoginService.handleCallback(provider, code, state);
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(redirectUrl)).build();
    }

    @Operation(summary = "第三方登录一次性换取 ResearchOS 令牌")
    @WebLog
    @PostMapping("/oauth/exchange")
    public Result<AuthResponse> exchange(@Valid @RequestBody OAuthExchangeRequest request,
                                         HttpServletRequest httpRequest) {
        rateLimiter.check("rate:oauth-exchange:" + RequestIps.of(httpRequest), 20, Duration.ofMinutes(1));
        return Result.success(oauth2LoginService.exchangeLoginCode(request.code()));
    }
}
