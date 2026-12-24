package com.researchos.settings.dto;

/**
 * 用户启动偏好响应。
 */
public record StartupPreferenceResponse(
        String startupMode,
        boolean onboardingCompleted,
        String lastIntroVersion,
        boolean reduceMotion
) {
}
