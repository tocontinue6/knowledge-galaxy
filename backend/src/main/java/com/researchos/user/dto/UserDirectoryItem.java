package com.researchos.user.dto;

/**
 * 用户目录条目：仅用于选择分享对象，不返回密码、角色内部码等敏感字段。
 */
public record UserDirectoryItem(
        Long id,
        String displayName,
        String email,
        boolean mentorVerified,
        String researchField
) {
}
