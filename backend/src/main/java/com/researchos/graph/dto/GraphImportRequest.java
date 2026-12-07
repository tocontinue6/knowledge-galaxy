package com.researchos.graph.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 知识图谱导入：节点与关系可同时导入，节点按 id/标题复用，缺失时创建待审核知识。
 */
public record GraphImportRequest(
        @Valid
        @Size(max = 500, message = "一次最多导入 500 个节点")
        List<ImportNode> nodes,

        @Valid
        @Size(max = 2000, message = "一次最多导入 2000 条关系")
        List<ImportEdge> edges
) {
}
