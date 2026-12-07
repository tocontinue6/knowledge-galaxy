package com.researchos.moderation.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 管理员处理举报：TAKE_DOWN 下架资源，DISMISS 驳回举报。
 */
public record ReportHandleRequest(
        @NotBlank(message = "处理动作不能为空")
        String action,

        @NotBlank(message = "处理说明不能为空")
        String note
) {
}
