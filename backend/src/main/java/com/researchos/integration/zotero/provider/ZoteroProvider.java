package com.researchos.integration.zotero.provider;

import java.util.List;

/**
 * Zotero 统一业务接口：业务层只依赖本接口，不感知 Web API 的 JSON 结构与 HTTP 细节。
 * 首期只实现读取能力；写操作（批注写回）仅定义签名，调用时抛出 UnsupportedOperationException。
 * LocalZoteroProvider（Desktop Local API）为后续阶段预留。
 */
public interface ZoteroProvider {

    /** 当前连接可访问的文献库：个人 Library + 已加入的群组 Library */
    List<LibraryInfo> getLibraries(ZoteroConnectionContext context);

    /** 指定文献库下的 Collection 列表（含层级 parentKey） */
    List<CollectionInfo> getCollections(ZoteroConnectionContext context, String libraryType, String libraryId);

    /** 指定文献库（可按 Collection 过滤）的顶层条目分页 */
    ItemPage getItems(ZoteroConnectionContext context, String libraryType, String libraryId,
                      String collectionKey, int page, int pageSize);

    /** 单个条目详情：元数据 + 附件摘要 + 批注数量 */
    ItemDetail getItem(ZoteroConnectionContext context, String libraryType, String libraryId, String itemKey);

    /** 下载附件二进制（仅可访问的云端附件；linked file 等不可下载附件由调用方跳过） */
    FileContent downloadAttachment(ZoteroConnectionContext context, String libraryType, String libraryId,
                                   String attachmentKey);

    /** 读取条目的批注明细（Zotero annotation 子项）；批注坐标与原始 JSON 由 Mapper 转换为内部模型 */
    List<AnnotationInfo> getItemAnnotations(ZoteroConnectionContext context, String libraryType,
                                            String libraryId, String itemKey);

    /** 增量拉取：返回自 sinceVersion 之后变更的顶层条目与当前库最新版本（用于手动增量同步） */
    ChangedItems fetchChangedItems(ZoteroConnectionContext context, String libraryType,
                                   String libraryId, long sinceVersion);

    /** 写操作预留：首期不开放 Zotero 批注写回 */
    default void createAnnotation(ZoteroConnectionContext context, Object request) {
        throw new UnsupportedOperationException("本期不开放 Zotero 批注写回");
    }

    default void updateAnnotation(ZoteroConnectionContext context, Object request) {
        throw new UnsupportedOperationException("本期不开放 Zotero 批注写回");
    }

    default void deleteAnnotation(ZoteroConnectionContext context, String annotationKey, String version) {
        throw new UnsupportedOperationException("本期不开放 Zotero 批注写回");
    }

    record LibraryInfo(String libraryType, String libraryId, String name) {
    }

    record CollectionInfo(String key, String name, String parentKey, long version) {
    }

    record ItemSummary(String key, String title, String itemType, List<String> creators,
                       String year, String publicationTitle, String doi, long version) {
    }

    record ItemPage(List<ItemSummary> items, int total) {
    }

    record AttachmentInfo(String key, String title, String contentType, String linkMode) {
    }

    record ItemDetail(ItemSummary item, List<AttachmentInfo> attachments, int annotationCount) {
    }

    record FileContent(byte[] bytes, String contentType) {
    }

    record AnnotationInfo(String key, long version, String annotationType, String annotationText,
                          String annotationComment, String annotationColor, String positionJson,
                          String sortIndex, List<String> tags) {
    }

    record ChangedItems(List<ItemSummary> items, long latestVersion) {
    }
}
