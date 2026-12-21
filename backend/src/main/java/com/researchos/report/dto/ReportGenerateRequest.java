package com.researchos.report.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 分析报告生成请求：在分析报告页面选择项目与文献后主动生成。
 * 单篇分析要求恰好 1 篇，多文献比较要求 2-4 篇，数量由服务层校验并返回 42200。
 */
public record ReportGenerateRequest(
        @NotNull(message = "请选择项目")
        Long projectId,
        @NotBlank(message = "请选择报告类型")
        String reportType,
        @NotEmpty(message = "请选择文献")
        List<Long> paperIds
) {
}
