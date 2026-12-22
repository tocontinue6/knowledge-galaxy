package com.researchos.integration.zotero.dto;

import java.time.LocalDateTime;

/**
 * Zotero 连接信息：不包含任何凭证明文或密文。
 */
public record ZoteroConnectionResponse(
        Long id,
        String provider,
        String externalUserId,
        String externalUsername,
        String credentialType,
        String permissionScope,
        String status,
        LocalDateTime lastSyncAt,
        String lastSyncStatus,
        String lastSyncMessage,
        LocalDateTime createdAt
) {
}
