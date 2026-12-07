package com.researchos.profile.dto;

import com.researchos.search.dto.PublicAchievementItem;
import com.researchos.search.dto.PublicGroupItem;

import java.util.List;

/**
 * 公开个人主页响应。不包含邮箱、角色内部码等敏感字段；
 * profilePublic=false 且访问者非本人/管理员时，仅返回展示名、导师认证与公开标记。
 */
public record PublicProfileResponse(
        Long id,
        String displayName,
        boolean mentorVerified,
        String researchField,
        String researchInterests,
        String bio,
        boolean profilePublic,
        List<PublicAchievementItem> publicAchievements,
        List<PublicGroupItem> publicGroups
) {
}
