package com.researchos.model.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 档案启用/停用：停用后的档案不再出现在模型切换面板，也不能被会话引用。
 */
public record ModelProfileStatusRequest(
        @NotBlank(message = "请指定档案状态")
        @Pattern(regexp = "ACTIVE|DISABLED", message = "状态仅支持 ACTIVE / DISABLED")
        String status
) {
}
