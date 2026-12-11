package com.researchos.graph.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 发起项目知识图谱草稿生成：AI 抽取节点后直接生成候选关系。
 */
public record GraphDraftRequest(@NotNull(message = "缺少文献标识") Long paperId) {
}
