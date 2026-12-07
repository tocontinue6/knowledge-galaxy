package com.researchos.collab.dto;

import java.time.LocalDateTime;

/**
 * 加入申请详情。applicantName 为系统账号名，name 为表单填写的真实姓名。
 */
public record GroupApplicationResponse(
        Long id,
        Long groupId,
        Long applicantId,
        String applicantName,
        String name,
        String major,
        String grade,
        String intro,
        String researchExperience,
        String interests,
        String skills,
        String attachmentUrl,
        String status,
        String rejectReason,
        Long reviewedBy,
        LocalDateTime reviewedAt,
        LocalDateTime deadlineAt,
        LocalDateTime createdAt
) {
}
