package com.researchos.settings.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 补设登录邮箱：仅允许当前无登录邮箱的账号（如 Zotero 首次登录自动创建）设置一次。
 */
public record SetLoginEmailRequest(
        @NotBlank(message = "邮箱不能为空")
        @Email(message = "邮箱格式不正确")
        @Size(max = 128, message = "邮箱过长")
        String email
) {
}
