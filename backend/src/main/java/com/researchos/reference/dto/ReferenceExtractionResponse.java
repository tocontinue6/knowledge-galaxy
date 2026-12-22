package com.researchos.reference.dto;

import java.util.List;

/**
 * 一次 GROBID 参考文献提取结果：核心论文头部元数据 + 已入库的结构化参考文献列表。
 */
public record ReferenceExtractionResponse(
        Long projectId,
        Long corePaperId,
        String headerTitle,
        List<String> headerAuthors,
        Integer headerYear,
        String headerDoi,
        int referenceCount,
        List<ReferencePaperResponse> references) {
}
