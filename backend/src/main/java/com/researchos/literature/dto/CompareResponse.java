package com.researchos.literature.dto;

import java.util.List;

/**
 * 多文献比较结果。excluded 列出因未解析/无权限被排除的文献，前端需显式提示。
 */
public record CompareResponse(
        List<Long> comparedPaperIds,
        List<ExcludedPaper> excluded,
        Object result,
        String modelName,
        String status
) {

    public record ExcludedPaper(Long paperId, String reason) {
    }
}
