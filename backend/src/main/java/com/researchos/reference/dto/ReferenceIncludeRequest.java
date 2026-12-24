package com.researchos.reference.dto;

import java.util.List;

/**
 * 确认纳入项目文献：勾选推荐的候选论文（引用文献或后续被引文献）后执行。
 */
public record ReferenceIncludeRequest(List<Long> referenceIds) {
}
