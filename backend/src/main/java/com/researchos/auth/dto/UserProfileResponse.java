package com.researchos.auth.dto;

/**
 * 当前用户信息（不含密码等敏感字段）。导师认证与个人档案用于科研小组和个人主页。
 */
public record UserProfileResponse(
        Long id,
        String email,
        String displayName,
        String role,
        String status,
        boolean mentorVerified,
        String researchField,
        String researchInterests,
        String bio,
        boolean profilePublic
) {
}
