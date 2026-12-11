package com.researchos.model.dto;

import java.util.List;

/**
 * 草稿连通性测试结果：失败也返回 200，前端用行内卡片展示状态、错误摘要与排查建议。
 */
public record ModelProfileDraftTestResponse(
        boolean success,
        long latencyMs,
        String modelName,
        String reply,
        Integer httpStatus,
        String errorSummary,
        List<String> suggestions
) {
}
