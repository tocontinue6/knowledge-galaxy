package com.researchos.reference.dto;

/**
 * 向后追踪（核心论文被引文献）检索结果摘要。
 * status 为 SUCCESS 表示业务执行成功；失败时使用明确业务状态码（如 OPENALEX_RATE_LIMIT），
 * message 提供可展示的原因说明，HTTP 200 不代表业务成功。
 */
public record ReferenceCitingSearchResponse(
        Long projectId,
        Long corePaperId,
        int totalFetched,
        int createdCount,
        int updatedCount,
        int skippedCount,
        String status,
        String message) {
}
