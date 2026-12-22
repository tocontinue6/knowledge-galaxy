package com.researchos.integration.zotero.provider;

import java.util.List;

/**
 * Zotero Desktop Local API 预留实现：首期不注册为 Bean，也不开放本地桥接；
 * 后续接入 Desktop Agent 时实现同一 ZoteroProvider 接口，业务层无需改动。
 */
public class LocalZoteroProvider implements ZoteroProvider {

    @Override
    public List<LibraryInfo> getLibraries(ZoteroConnectionContext context) {
        throw new UnsupportedOperationException("Zotero Local API 尚未启用");
    }

    @Override
    public List<CollectionInfo> getCollections(ZoteroConnectionContext context, String libraryType, String libraryId) {
        throw new UnsupportedOperationException("Zotero Local API 尚未启用");
    }

    @Override
    public ItemPage getItems(ZoteroConnectionContext context, String libraryType, String libraryId,
                             String collectionKey, int page, int pageSize) {
        throw new UnsupportedOperationException("Zotero Local API 尚未启用");
    }

    @Override
    public ItemDetail getItem(ZoteroConnectionContext context, String libraryType, String libraryId, String itemKey) {
        throw new UnsupportedOperationException("Zotero Local API 尚未启用");
    }

    @Override
    public FileContent downloadAttachment(ZoteroConnectionContext context, String libraryType, String libraryId,
                                          String attachmentKey) {
        throw new UnsupportedOperationException("Zotero Local API 尚未启用");
    }

    @Override
    public List<AnnotationInfo> getItemAnnotations(ZoteroConnectionContext context, String libraryType,
                                                   String libraryId, String itemKey) {
        throw new UnsupportedOperationException("Zotero Local API 尚未启用");
    }

    @Override
    public ChangedItems fetchChangedItems(ZoteroConnectionContext context, String libraryType,
                                          String libraryId, long sinceVersion) {
        throw new UnsupportedOperationException("Zotero Local API 尚未启用");
    }
}
