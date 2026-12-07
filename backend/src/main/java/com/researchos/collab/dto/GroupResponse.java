package com.researchos.collab.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 科研小组详情。myRole 表达当前用户身份（MENTOR / LEADER / MEMBER / NONE），
 * canManage 表示是否可执行管理操作（导师或管理员），memberCount 只统计 ACTIVE 成员，
 * reviewDeadlineDays 为平台参数中的加入申请审核时限（天），供前端提示使用。
 */
public record GroupResponse(
        Long id,
        String name,
        Long mentorId,
        String mentorName,
        String description,
        String researchFields,
        List<String> keywords,
        String recruitStatus,
        Integer recruitCount,
        String recruitRequirements,
        String teamFeatures,
        String achievements,
        String mentorIntro,
        String visibility,
        Integer maxMembers,
        String status,
        long memberCount,
        String myRole,
        boolean canManage,
        Integer reviewDeadlineDays,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
