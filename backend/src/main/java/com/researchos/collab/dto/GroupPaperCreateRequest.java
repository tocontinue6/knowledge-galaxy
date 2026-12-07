package com.researchos.collab.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 共享文献到小组。paperId 必须是当前用户可访问的文献。
 */
public record GroupPaperCreateRequest(
        @NotNull(message = "请选择要共享的文献")
        Long paperId,

        @Size(max = 500, message = "共享说明不能超过 500 字")
        String note
) {
}
