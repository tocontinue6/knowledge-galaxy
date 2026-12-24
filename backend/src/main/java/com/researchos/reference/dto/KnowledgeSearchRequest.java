package com.researchos.reference.dto;

import java.util.List;

/**
 * 基于知识节点检索请求：nodeIds 为空表示使用核心论文正式图谱全部优先锚点。
 */
public record KnowledgeSearchRequest(List<Long> nodeIds) {
}
