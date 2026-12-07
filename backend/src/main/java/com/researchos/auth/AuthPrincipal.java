package com.researchos.auth;

/**
 * 已认证主体。只保留鉴权必需的最小信息，避免把实体放进 SecurityContext。
 */
public record AuthPrincipal(Long userId, String roleCode) {
}
