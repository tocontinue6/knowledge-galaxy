package com.researchos.model.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 切换演示模式。enabled=true 表示强制离线 Mock，false 表示按所选模型真实调用。
 */
public record DemoModeRequest(
        @NotNull(message = "请指定演示模式开关状态")
        Boolean enabled
) {
}
