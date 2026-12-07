package com.researchos.share.dto;

import java.time.LocalDateTime;

/**
 * 调整分享：permission 为空表示不修改；expiresAt 为空表示改为长期有效。
 */
public record ShareUpdateRequest(
        String permission,
        LocalDateTime expiresAt
) {
}
