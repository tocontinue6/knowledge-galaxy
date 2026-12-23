package com.researchos.literature.dto;

import java.util.List;

/**
 * DOI 快速导入结果：已创建项目文献；pdfAvailable 表示是否同时获取到可解析的 PDF 全文。
 */
public record DoiImportResponse(
        Long paperId,
        Long projectId,
        String title,
        List<String> authors,
        Integer publicationYear,
        String journal,
        String doi,
        boolean pdfAvailable,
        Long fileId,
        Long parseTaskId,
        String message
) {
}
