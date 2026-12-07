package com.researchos.graph.dto;

import jakarta.validation.constraints.Size;

/**
 * 导入关系：端点可用 id 或标题指定，标题缺失时自动创建概念节点。
 */
public record ImportEdge(
        Long sourceId,
        Long targetId,
        @Size(max = 255, message = "起点标题不能超过 255 字")
        String sourceTitle,
        @Size(max = 255, message = "终点标题不能超过 255 字")
        String targetTitle,
        @Size(max = 32, message = "关系类型不能超过 32 字")
        String relationType,
        @Size(max = 255, message = "关系标签不能超过 255 字")
        String label,
        @Size(max = 1000, message = "关系说明不能超过 1000 字")
        String description,
        Double confidence
) {
}
