package com.researchos.reference.candidate;

import java.util.List;

/**
 * 核心论文正式知识图谱中的检索锚点。
 * 仅从已审核通过的正式图谱节点提取，优先研究方法/模型/算法/关键技术，
 * 其次理论/核心概念与具体实现模块；不把普通数据集、指标和背景作为主要锚点。
 */
public record KnowledgeAnchor(
        Long nodeId,
        String title,
        String canonicalName,
        String englishName,
        List<String> aliases,
        String knowledgeType,
        String category,
        String description,
        String parentTitle,
        List<String> evidenceTexts,
        int priority) {

    /** 用于 AI 精筛与检索展示的完整名称线索。 */
    public String displayName() {
        if (canonicalName != null && !canonicalName.isBlank()) {
            return canonicalName;
        }
        return title == null ? "" : title;
    }

    /** 优先用于英文文献检索的名称：英文名优先，否则规范名/原标题。 */
    public String searchTerm() {
        if (englishName != null && !englishName.isBlank()) {
            return englishName;
        }
        return displayName();
    }
}
