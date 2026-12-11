package com.researchos.knowledge.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 批量审核请求：action 取 APPROVE / REJECT，驳回时 note 必填（服务层校验）。
 */
public record BatchReviewRequest(
        @NotEmpty(message = "请选择要审核的记录")
        List<Long> ids,
        @NotBlank(message = "缺少审核动作")
        String action,
        @Size(max = 500, message = "审核意见不能超过 500 字")
        String note
) {
}
