package com.researchos.collab.dto;

import jakarta.validation.constraints.Size;

/**
 * 提交退出小组申请，reason 可选，最多 500 字。
 */
public record GroupExitRequestCreateRequest(
        @Size(max = 500, message = "退出理由不能超过 500 字")
        String reason
) {
}
