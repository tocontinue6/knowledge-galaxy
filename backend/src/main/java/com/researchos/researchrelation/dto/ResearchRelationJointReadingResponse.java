package com.researchos.researchrelation.dto;

import java.util.List;

/**
 * 基于已保存研究关系的联合阅读数据：只读取保存结果，不重新调用 AI 进行关系分析。
 */
public record ResearchRelationJointReadingResponse(
        Long projectId,
        Long corePaperId,
        String corePaperTitle,
        Long mainlineId,
        Long mainlineNodeId,
        String mainlineNodeTitle,
        List<ResearchRelationJointPaper> papers,
        List<ResearchRelationJointRelation> relations) {
}
