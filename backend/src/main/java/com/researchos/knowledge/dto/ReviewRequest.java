package com.researchos.knowledge.dto;

import jakarta.validation.constraints.Size;

/**
 * 审核请求。驳回时 note 必填，由服务层校验。
 */
public record ReviewRequest(
        @Size(max = 500, message = "审核意见不能超过 500 字")
        String note
) {
}
