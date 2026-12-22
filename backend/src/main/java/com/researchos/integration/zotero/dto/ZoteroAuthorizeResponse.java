package com.researchos.integration.zotero.dto;

/**
 * 发起 Zotero 授权响应：前端跳转 authorizeUrl，state 仅用于排查（一次性使用）。
 */
public record ZoteroAuthorizeResponse(String authorizeUrl, String state) {
}
