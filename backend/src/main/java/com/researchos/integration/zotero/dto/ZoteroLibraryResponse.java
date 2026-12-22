package com.researchos.integration.zotero.dto;

/**
 * 可访问的 Zotero 文献库：个人库（USER）或群组库（GROUP）。
 */
public record ZoteroLibraryResponse(String libraryType, String libraryId, String name) {
}
