package com.researchos.research.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 科研成果新建/编辑请求。
 * achievementType 只允许 PAPER / PATENT / COMPETITION / SOFTWARE；
 * status 只允许 IN_PROGRESS / SUBMITTED / PUBLISHED / ACHIEVED；publicVisible 取 0 或 1。
 */
public record AchievementRequest(
        @NotBlank(message = "成果标题不能为空")
        @Size(max = 500, message = "成果标题不能超过 500 字")
        String title,

        String achievementType,

        String status,

        LocalDate achievedAt,

        @Size(max = 255, message = "发表/获奖平台不能超过 255 字")
        String venue,

        @Size(max = 64, message = "作者顺序不能超过 64 字")
        String authorOrder,

        @Size(max = 1000, message = "证明链接不能超过 1000 字")
        String proofUrl,

        String description,

        Integer publicVisible
) {
}
