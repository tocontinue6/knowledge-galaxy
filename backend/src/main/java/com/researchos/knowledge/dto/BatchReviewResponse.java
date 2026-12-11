package com.researchos.knowledge.dto;

/**
 * 批量审核结果：reviewed 实际处理数，skipped 非待审核或不属于项目的跳过数。
 */
public record BatchReviewResponse(int reviewed, int skipped) {
}
