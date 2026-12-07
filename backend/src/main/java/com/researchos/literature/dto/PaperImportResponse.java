package com.researchos.literature.dto;

import java.util.List;

/**
 * 文献导入结果：新建的文献视图，parseStatus 为 PENDING，等待上传 PDF 后解析。
 */
public record PaperImportResponse(
        Long paperId,
        Long projectId,
        String title,
        List<String> authors,
        Integer publicationYear,
        String journal,
        String doi,
        String parseStatus
) {
}
