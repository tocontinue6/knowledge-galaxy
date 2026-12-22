package com.researchos.auth.oauth.dto;

/**
 * 发起第三方 OAuth2 授权响应：前端跳转 authorizeUrl，state 一次性使用。
 */
public record OAuth2AuthorizeResponse(String authorizeUrl, String state) {
}
