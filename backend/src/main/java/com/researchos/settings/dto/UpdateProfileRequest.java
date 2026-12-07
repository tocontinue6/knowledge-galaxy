package com.researchos.settings.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 修改账户资料与个人科研档案。导师认证状态不允许用户自行修改。
 */
public record UpdateProfileRequest(
        @NotBlank(message = "显示名称不能为空")
        @Size(max = 64, message = "显示名称不能超过 64 字")
        String displayName,

        @Size(max = 128, message = "研究领域不能超过 128 字")
        String researchField,

        @Size(max = 500, message = "关注方向不能超过 500 字")
        String researchInterests,

        @Size(max = 1000, message = "个人简介不能超过 1000 字")
        String bio,

        Boolean profilePublic
) {
}
