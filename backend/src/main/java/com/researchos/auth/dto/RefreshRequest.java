package com.researchos.auth.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 刷新令牌请求。
 */
public record RefreshRequest(
        @NotBlank(message = "刷新令牌不能为空")
        String refreshToken
) {
}
