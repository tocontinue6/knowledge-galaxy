package com.researchos.insight.dto;

import jakarta.validation.constraints.Size;

/**
 * 编辑科研空白：允许修订描述与可行性判断。
 */
public record ResearchGapUpdateRequest(
        @Size(max = 255, message = "标题不能超过 255 字")
        String title,

        @Size(max = 20000, message = "描述不能超过 20000 字")
        String description,

        String gapType,
        String rationale,
        String feasibility,
        String potentialValue,
        @Size(max = 500, message = "纠错说明不能超过 500 字")
        String correctionNote
) {
}
