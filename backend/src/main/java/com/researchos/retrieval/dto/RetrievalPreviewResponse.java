package com.researchos.retrieval.dto;

import java.util.List;

/**
 * 检索预览响应。mode=HYBRID 表示双路召回，KEYWORD_ONLY 表示无可用向量时的降级。
 * context 为按分数裁剪后的上下文，可直接作为后续问答的提示词素材。
 */
public record RetrievalPreviewResponse(String query, String mode, boolean degraded, boolean vectorReady,
                                       int topK, long elapsedMs, List<RetrievalItem> items,
                                       String context) {
}
