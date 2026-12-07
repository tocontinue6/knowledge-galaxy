package com.researchos.collab.dto;

import jakarta.validation.constraints.Size;

/**
 * 审核退出申请。驳回时 rejectReason 必填，会随通知发送给申请人；通过时忽略。
 */
public record ExitRequestReviewRequest(
        @Size(max = 500, message = "驳回说明不能超过 500 字")
        String rejectReason
) {
}
