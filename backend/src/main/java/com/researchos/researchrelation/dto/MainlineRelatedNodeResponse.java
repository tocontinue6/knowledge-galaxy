package com.researchos.researchrelation.dto;

import java.util.List;

/**
 * 研究主线方法节点关联入口响应：某核心论文方法节点下有效关联论文（按相关度排序）。
 */
public record MainlineRelatedNodeResponse(
        Long mainlineId,
        Long nodeId,
        String nodeTitle,
        String stage,
        List<MainlineRelatedPaperItem> papers) {
}
