package com.researchos.agent.usage.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 用量预估请求。action 取值 CHAT / SELECTION_ASK / SUMMARIZE / TRANSLATE / COLLECT_LINKS。
 */
public record UsageEstimateRequest(
        @NotBlank String action,
        Long paperId,
        String targetLang,
        @Valid Selection selection,
        Long modelProfileId
) {

    /** 选区上下文：PDF 用页码与坐标，docx 用段落与字符偏移。 */
    public record Selection(
            Integer pageFrom,
            Integer pageTo,
            @Size(max = 4000) String text,
            Integer paragraphIndex,
            Integer charOffset
    ) {
    }
}
