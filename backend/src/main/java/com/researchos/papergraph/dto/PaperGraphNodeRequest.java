package com.researchos.papergraph.dto;

import java.util.Map;

/**
 * 草稿 / 正式图谱节点创建或编辑请求（编辑时字段为空表示保持原值）。
 */
public record PaperGraphNodeRequest(
        Long parentId,
        String board,
        String knowledgeType,
        String title,
        String summary,
        String content,
        String claimNature,
        String methodNature,
        Map<String, Object> attributes,
        Boolean needsConfirmation,
        Integer sortOrder) {
}
