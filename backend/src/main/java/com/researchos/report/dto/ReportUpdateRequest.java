package com.researchos.report.dto;

/**
 * 报告编辑请求：content 为空表示只更新标题或批注，不产生新版本。
 */
public record ReportUpdateRequest(
        String title,
        Object content,
        String remark,
        String changeNote
) {
}
