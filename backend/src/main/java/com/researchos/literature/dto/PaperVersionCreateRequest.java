package com.researchos.literature.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 版本档案新增请求：versionLabel 必填（如 arXiv v1、会议版、期刊版）。
 */
public record PaperVersionCreateRequest(
        @NotBlank(message = "版本标识不能为空")
        @Size(max = 64, message = "版本标识不能超过 64 个字符")
        String versionLabel,
        @Size(max = 255, message = "发表场所不能超过 255 个字符")
        String venue,
        LocalDate publishedAt,
        @Size(max = 500, message = "备注不能超过 500 个字符")
        String note
) {
}
