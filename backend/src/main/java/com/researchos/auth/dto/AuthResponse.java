package com.researchos.auth.dto;

/**
 * 登录/注册/刷新统一返回：令牌对 + 有效期 + 用户信息。
 */
public record AuthResponse(
        String accessToken,
        String refreshToken,
        long expiresIn,
        UserProfileResponse user
) {
}
