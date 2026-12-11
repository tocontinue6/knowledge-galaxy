package com.researchos.model.dto;

/**
 * 用户 AI 偏好：演示模式当前值、是否用户手动设置，以及平台默认值说明。
 */
public record AiPreferenceResponse(
        boolean demoMode,
        boolean manualOverride,
        boolean fallbackEnabled,
        String platformProvider,
        boolean defaultDemoMode
) {
}
