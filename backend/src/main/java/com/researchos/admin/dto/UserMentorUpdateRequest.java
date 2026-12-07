package com.researchos.admin.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 管理端导师认证标记请求。
 */
public record UserMentorUpdateRequest(
        @NotNull(message = "缺少导师认证标记")
        Boolean mentorVerified
) {
}
