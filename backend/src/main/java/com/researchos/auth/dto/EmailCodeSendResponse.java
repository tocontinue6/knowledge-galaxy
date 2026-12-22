package com.researchos.auth.dto;

/**
 * 邮箱登录验证码响应。debugCode 仅在开发环境且开启调试时返回。
 */
public record EmailCodeSendResponse(
        String message,
        String debugCode
) {
}
