package com.researchos.auth.oauth.dto;

/**
 * 登录方式可用性：前端据此展示/禁用第三方登录按钮。
 */
public record AuthProvidersResponse(
        boolean password,
        boolean emailCode,
        boolean zotero,
        boolean google,
        boolean github
) {
}
