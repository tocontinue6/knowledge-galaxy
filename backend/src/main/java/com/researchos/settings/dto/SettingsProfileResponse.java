package com.researchos.settings.dto;

import java.time.LocalDateTime;

/**
 * 账户资料（设置页）。不返回密码散列等敏感字段。
 */
public record SettingsProfileResponse(Long id, String email, String displayName, String roleCode,
                                      String status, boolean mentorVerified, String researchField,
                                      String researchInterests, String bio, boolean profilePublic,
                                      LocalDateTime lastLoginAt, LocalDateTime createdAt) {
}
