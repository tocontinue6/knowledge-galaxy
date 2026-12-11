package com.researchos.model.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 主模型失败时是否自动回退平台默认模型。
 */
public record FallbackEnabledRequest(
        @NotNull(message = "请指定回退开关状态")
        Boolean enabled
) {
}
