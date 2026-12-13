package com.researchos.graph.dto;

import java.util.List;

/**
 * 跨论文探索分组：key 稳定，label 与说明由后端统一给出，
 * 前端不自行推断分组语义。
 */
public record CrossPaperGroupResponse(
        String key,
        String label,
        String description,
        List<CrossPaperItemResponse> papers
) {
}
