package com.researchos.search.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 公开成果响应，achievementType 与 status 保留后端枚举值，由前端映射中文。
 */
public record PublicAchievementItem(
        Long id,
        String title,
        String achievementType,
        String status,
        LocalDate achievedAt,
        String venue,
        String description
) {
}
