package com.researchos.reference.dto;

import java.util.List;

/**
 * 批量检索请求：referenceIds 为空时检索该核心论文下全部有效引用文献。
 */
public record ReferenceSearchRequest(List<Long> referenceIds) {
}
