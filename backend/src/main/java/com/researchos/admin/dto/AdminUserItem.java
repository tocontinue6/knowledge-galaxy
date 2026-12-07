package com.researchos.admin.dto;

import java.time.LocalDateTime;

/**
 * 管理端用户列表行。只暴露管理所需的公开字段，永不包含 password_hash。
 */
public record AdminUserItem(
        Long id,
        String email,
        String displayName,
        String roleCode,
        String status,
        boolean mentorVerified,
        String researchField,
        boolean profilePublic,
        LocalDateTime createdAt,
        LocalDateTime lastLoginAt
) {
}
