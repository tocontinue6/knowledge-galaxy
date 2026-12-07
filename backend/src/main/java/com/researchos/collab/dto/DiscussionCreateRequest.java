package com.researchos.collab.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 发起讨论。parentId 非空表示回复同组内的某条讨论。
 */
public record DiscussionCreateRequest(
        @NotBlank(message = "讨论内容不能为空")
        String content,

        Long paperId,
        Long parentId
) {
}
