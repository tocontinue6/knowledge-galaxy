package com.researchos.graph.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 导入节点：id 可选（备份恢复时使用），标题必填。
 */
public record ImportNode(
        Long id,
        @NotBlank(message = "节点标题不能为空")
        @Size(max = 255, message = "节点标题不能超过 255 字")
        String title,
        @Size(max = 255, message = "节点别名不能超过 255 字")
        String alias,
        String content,
        String knowledgeType,
        String reviewStatus
) {
}
