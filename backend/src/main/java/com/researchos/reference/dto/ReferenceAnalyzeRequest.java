package com.researchos.reference.dto;

import java.util.List;

/**
 * 发起引用文献匹配定级与 AI 重要程度分析任务。
 * referenceIds 为空表示处理该核心论文下全部有效引用文献。
 */
public record ReferenceAnalyzeRequest(List<Long> referenceIds) {
}
