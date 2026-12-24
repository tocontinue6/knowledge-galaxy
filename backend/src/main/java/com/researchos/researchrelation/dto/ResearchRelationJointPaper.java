package com.researchos.researchrelation.dto;

import com.researchos.crosspaper.dto.CrossPaperDtos.JointReadingEvidence;

import java.util.List;

/**
 * 研究关系联合阅读中的单篇论文：基础文件信息与已保存研究关系对应的原文证据。
 */
public record ResearchRelationJointPaper(
        Long paperId,
        String title,
        Long fileId,
        String fileType,
        Integer pageCount,
        String role,
        List<JointReadingEvidence> evidences) {
}
