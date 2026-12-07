package com.researchos.moderation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 提交举报：资源类型限 KNOWLEDGE / ACHIEVEMENT / PAPER。
 */
public record ReportCreateRequest(
        @NotBlank(message = "资源类型不能为空")
        String resourceType,

        @NotNull(message = "资源 ID 不能为空")
        Long resourceId,

        @NotBlank(message = "举报原因不能为空")
        @Size(max = 64, message = "举报原因不能超过 64 字")
        String reason,

        @Size(max = 1000, message = "举报说明不能超过 1000 字")
        String description
) {
}
