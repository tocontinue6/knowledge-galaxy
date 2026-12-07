package com.researchos.literature.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 把已有文献关联到项目。
 */
public record LinkPaperRequest(
        @NotNull(message = "文献 ID 不能为空")
        Long paperId
) {
}
