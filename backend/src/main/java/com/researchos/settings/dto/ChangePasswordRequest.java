package com.researchos.settings.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 修改密码。新密码长度 8-64；已有密码的账号需校验原密码（失败返回 40101），
 * Zotero 首次登录自动创建的账号尚无密码，oldPassword 可为空直接首次设置。
 */
public record ChangePasswordRequest(@Size(max = 64, message = "原密码过长") String oldPassword,
                                    @NotBlank(message = "新密码不能为空")
                                    @Size(min = 8, max = 64, message = "新密码长度需为 8-64 位") String newPassword) {
}
