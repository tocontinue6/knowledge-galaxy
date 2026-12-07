package com.researchos.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 管理端启用/禁用账号请求，状态只允许 ACTIVE 与 DISABLED。
 */
public record UserStatusUpdateRequest(
        @NotBlank(message = "缺少目标状态")
        @Pattern(regexp = "ACTIVE|DISABLED", message = "状态只能为 ACTIVE 或 DISABLED")
        String status
) {
}
