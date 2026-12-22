package com.researchos.integration.zotero.dto;

import java.util.List;

/**
 * 当前用户的 Zotero 连接列表；devApiKeyEnabled 仅在非 prod 且开关开启时为 true。
 */
public record ZoteroConnectionsResponse(
        List<ZoteroConnectionResponse> connections,
        boolean devApiKeyEnabled
) {
}
