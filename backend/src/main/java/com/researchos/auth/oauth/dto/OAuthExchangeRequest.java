package com.researchos.auth.oauth.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 第三方登录换取令牌请求：一次性 login code。
 */
public record OAuthExchangeRequest(
        @NotBlank(message = "登录换取码不能为空")
        String code
) {
}
