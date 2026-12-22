package com.researchos.integration.zotero.dto;

/**
 * Zotero Collection（分类）：parentKey 为空表示顶层；仅保存外部映射，不自动创建 ResearchOS 文件夹。
 */
public record ZoteroCollectionResponse(
        String key,
        String name,
        String parentKey,
        long version
) {
}
