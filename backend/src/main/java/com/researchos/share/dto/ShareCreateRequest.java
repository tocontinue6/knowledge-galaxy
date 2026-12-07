package com.researchos.share.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

/**
 * 创建定向分享。permission 缺省为 VIEW；expiresAt 为空表示长期有效。
 */
public record ShareCreateRequest(
        @NotBlank(message = "资源类型不能为空")
        String resourceType,

        @NotNull(message = "资源 ID 不能为空")
        Long resourceId,

        @NotNull(message = "目标用户不能为空")
        Long targetUserId,

        String permission,

        LocalDateTime expiresAt,

        @Size(max = 500, message = "分享备注不能超过 500 字")
        String note
) {
}
