package com.researchos.insight.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 手工记录科研空白 / 研究方向，直接以 APPROVED 状态保存。
 */
public record ResearchGapCreateRequest(
        @NotBlank(message = "标题不能为空")
        @Size(max = 255, message = "标题不能超过 255 字")
        String title,

        @NotBlank(message = "描述不能为空")
        @Size(max = 20000, message = "描述不能超过 20000 字")
        String description,

        String gapType,
        String rationale,
        String feasibility,
        String potentialValue,
        List<GapEvidence> evidence
) {
}
