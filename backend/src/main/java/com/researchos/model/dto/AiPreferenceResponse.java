package com.researchos.model.dto;

/**
 * 用户 AI 偏好：演示模式当前值、是否用户手动设置，以及平台默认值说明。
 * platformAllowed 表示当前账号是否允许使用服务端平台模型 API Key。
 */
public record AiPreferenceResponse(
        boolean demoMode,
        boolean manualOverride,
        boolean fallbackEnabled,
        String platformProvider,
        boolean defaultDemoMode,
        boolean platformAllowed
) {
}
