package com.researchos.auth.dto;

/**
 * 登出请求。允许不传刷新令牌，因此不加校验注解。
 */
public record LogoutRequest(String refreshToken) {
}
