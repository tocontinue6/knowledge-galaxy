package com.researchos.retrieval.dto;

/**
 * 向量重建请求。paperId 为空表示重建整个项目。
 */
public record EmbedRequest(Long paperId) {
}
