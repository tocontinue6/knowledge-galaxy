package com.researchos.auth.dto;

import java.time.LocalDateTime;

/**
 * 当前用户绑定的第三方登录身份。
 */
public record LoginIdentityResponse(
        Long id,
        String provider,
        String providerUserId,
        String providerUsername,
        LocalDateTime createdAt
) {
}
