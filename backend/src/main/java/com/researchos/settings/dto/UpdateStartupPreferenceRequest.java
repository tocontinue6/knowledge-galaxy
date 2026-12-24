package com.researchos.settings.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 更新启动偏好。字段为空表示保持原值，便于设置页与登录流程按需局部更新。
 */
public record UpdateStartupPreferenceRequest(
        @Pattern(regexp = "AUTO_FAST|SHOW_INTRO|ASK_EACH_TIME", message = "启动模式不合法")
        String startupMode,

        Boolean onboardingCompleted,

        @Size(max = 20, message = "产品介绍版本不能超过 20 字")
        String lastIntroVersion,

        Boolean reduceMotion
) {
}
