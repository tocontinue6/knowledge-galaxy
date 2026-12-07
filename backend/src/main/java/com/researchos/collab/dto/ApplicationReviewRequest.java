package com.researchos.collab.dto;

import jakarta.validation.constraints.Size;

/**
 * 审核加入申请。通过时 reason 忽略；驳回时 reason 作为驳回说明通知申请人。
 */
public record ApplicationReviewRequest(
        @Size(max = 500, message = "说明不能超过 500 字")
        String reason
) {
}
