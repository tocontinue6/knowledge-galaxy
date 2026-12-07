package com.researchos.settings.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 修改密码。新密码长度 8-64；旧密码校验失败返回 40101。
 */
public record ChangePasswordRequest(@NotBlank(message = "原密码不能为空") String oldPassword,
                                    @NotBlank(message = "新密码不能为空")
                                    @Size(min = 8, max = 64, message = "新密码长度需为 8-64 位") String newPassword) {
}
