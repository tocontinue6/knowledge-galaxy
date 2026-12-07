package com.researchos.importer.dto;

/**
 * 批量导入请求：content 为前端读取到的 CSV / JSON 文本，projectId 为导入目标项目。
 */
public record BatchImportRequest(
        String type,
        String format,
        Long projectId,
        String content
) {
}
