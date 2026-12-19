package com.researchos.papergraph.dto;

import java.util.List;

/**
 * 整图审核校验结果：errors 阻止审核通过，warnings 为需人工关注但可确认的提示。
 */
public record PaperGraphValidationResponse(
        boolean valid,
        List<String> errors,
        List<String> warnings,
        int pendingConfirmationCount) {
}
