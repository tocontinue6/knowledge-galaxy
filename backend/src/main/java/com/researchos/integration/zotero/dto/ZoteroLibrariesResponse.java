package com.researchos.integration.zotero.dto;

import java.util.List;

/**
 * 当前连接的 Zotero 可访问文献库列表（个人 + 群组）。
 */
public record ZoteroLibrariesResponse(
        Long integrationId,
        String externalUsername,
        List<ZoteroLibraryResponse> libraries
) {
}
