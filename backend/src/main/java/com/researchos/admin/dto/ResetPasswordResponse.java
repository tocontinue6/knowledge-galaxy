package com.researchos.admin.dto;

/**
 * 重置密码结果：临时密码只在本次响应中返回，不落日志、不入审计详情。
 */
public record ResetPasswordResponse(
        String temporaryPassword
) {
}
