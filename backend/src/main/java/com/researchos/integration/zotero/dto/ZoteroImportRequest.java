package com.researchos.integration.zotero.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 创建 Zotero 导入任务请求：scopeType 为 ALL / COLLECTION / COLLECTIONS / ITEMS；
 * COLLECTIONS 时 collectionKeys 指定多个待同步的文件夹（分类）；
 * includeAnnotations 首期保留字段（P1-4 批注导入使用）；allowDuplicates=true 时跳过疑似重复提示直接导入。
 */
public record ZoteroImportRequest(
        @NotNull(message = "请选择 Zotero 连接")
        Long integrationId,
        @NotBlank(message = "缺少文献库类型")
        String libraryType,
        @NotBlank(message = "缺少文献库标识")
        String libraryId,
        String scopeType,
        String collectionKey,
        List<String> collectionKeys,
        List<String> itemKeys,
        Boolean includeAnnotations,
        Boolean refreshMetadata,
        Boolean allowDuplicates
) {
}
