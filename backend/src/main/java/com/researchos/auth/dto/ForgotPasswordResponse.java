package com.researchos.auth.dto;

/**
 * 找回密码响应。debugCode 仅在开发环境且开启调试时返回，便于无邮件服务时联调。
 */
public record ForgotPasswordResponse(
        String message,
        String debugCode
) {
}
