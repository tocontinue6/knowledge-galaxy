package com.researchos.share.dto;

/** 共享图谱节点：包含内容，便于被分享者在同一页面阅读与编辑。 */
public record SharedGraphNodeItem(
        Long id,
        String title,
        String content,
        String knowledgeType,
        String reviewStatus
) {
}
