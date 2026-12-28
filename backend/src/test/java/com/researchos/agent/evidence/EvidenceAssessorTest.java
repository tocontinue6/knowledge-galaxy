package com.researchos.agent.evidence;

import com.researchos.agent.task.EvidenceBudgetProfile;
import com.researchos.agent.task.TaskPolicy;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 证据充分性评估矩阵：任务相关判定、数据查询 E4 概览、原文缺失/低分/冲突/截断。
 */
class EvidenceAssessorTest {

    private final EvidenceAssessor assessor = new EvidenceAssessor();
    private final EvidenceBudgetProfile profile =
            new EvidenceBudgetProfile("QA", 6000, 2400, 1800, 1200, 600, 1, 0.02);
    private final TaskPolicy projectAssistance =
            new TaskPolicy(false, true, true, TaskPolicy.OUTPUT_ANSWER_JSON);

    private EvidenceFacts facts(int evidenceCount, int chunk, int knowledge, int relation,
                                int relationEvidence, int candidates, double topScore,
                                boolean truncated, boolean conflict, String overview, String question) {
        return new EvidenceFacts(evidenceCount, chunk, knowledge, relation, relationEvidence,
                candidates, topScore, truncated, false, conflict, overview, question);
    }

    @Test
    void noEvidenceAndNoOverviewIsInsufficient() {
        EvidenceAssessment assessment = assessor.assess(
                facts(0, 0, 0, 0, 0, 0, 0d, false, false, "", "这篇论文用了什么方法？"),
                TaskPolicy.QA_DEFAULT, profile);

        assertThat(assessment.status()).isEqualTo(EvidenceStatus.INSUFFICIENT);
        assertThat(assessment.insufficient()).isTrue();
        assertThat(assessment.insufficientReasons()).contains(EvidenceAssessment.REASON_NO_EVIDENCE);
        assertThat(assessment.missingEvidenceTypes()).contains(EvidenceAssessment.MISSING_ANY_EVIDENCE);
        assertThat(assessment.retrievalSucceeded()).isFalse();
        assertThat(assessment.assessmentVersion()).isEqualTo("v1");
    }

    @Test
    void chunkWithEnoughScoreIsSufficient() {
        EvidenceAssessment assessment = assessor.assess(
                facts(1, 1, 0, 0, 0, 2, 0.5, false, false, "", "这篇论文用了什么方法？"),
                TaskPolicy.QA_DEFAULT, profile);

        assertThat(assessment.status()).isEqualTo(EvidenceStatus.SUFFICIENT);
        assertThat(assessment.insufficient()).isFalse();
        assertThat(assessment.citationAvailable()).isTrue();
        assertThat(assessment.retrievalSucceeded()).isTrue();
    }

    @Test
    void knowledgeOrGraphOnlyIsInsufficientForOriginalRequiredTask() {
        EvidenceAssessment knowledgeOnly = assessor.assess(
                facts(1, 0, 1, 0, 0, 1, 0d, false, false, "", "解释该方法的原理"),
                TaskPolicy.QA_DEFAULT, profile);
        assertThat(knowledgeOnly.status()).isEqualTo(EvidenceStatus.INSUFFICIENT);
        assertThat(knowledgeOnly.insufficientReasons())
                .contains(EvidenceAssessment.REASON_NO_ORIGINAL_CHUNK);
        assertThat(knowledgeOnly.missingEvidenceTypes())
                .contains(EvidenceAssessment.MISSING_ORIGINAL_CHUNK);
        assertThat(knowledgeOnly.citationAvailable()).isFalse();

        EvidenceAssessment graphClue = assessor.assess(
                facts(2, 0, 0, 2, 1, 3, 0d, false, false, "", "这些方法是什么关系"),
                TaskPolicy.QA_DEFAULT, profile);
        assertThat(graphClue.status()).isEqualTo(EvidenceStatus.INSUFFICIENT);
        assertThat(graphClue.citationAvailable()).isTrue();
    }

    @Test
    void lowScoreChunkIsInsufficient() {
        EvidenceAssessment assessment = assessor.assess(
                facts(1, 1, 0, 0, 0, 1, 0.001, false, false, "", "这个结果怎么解释"),
                TaskPolicy.QA_DEFAULT, profile);

        assertThat(assessment.status()).isEqualTo(EvidenceStatus.INSUFFICIENT);
        assertThat(assessment.insufficientReasons())
                .contains(EvidenceAssessment.REASON_LOW_CHUNK_SCORE);
    }

    @Test
    void conflictMarksPartial() {
        EvidenceAssessment assessment = assessor.assess(
                facts(1, 1, 0, 2, 0, 3, 0.6, false, true, "", "两种方法哪个更好"),
                TaskPolicy.QA_DEFAULT, profile);

        assertThat(assessment.status()).isEqualTo(EvidenceStatus.PARTIAL);
        assertThat(assessment.conflictDetected()).isTrue();
        assertThat(assessment.insufficientReasons()).contains(EvidenceAssessment.REASON_CONFLICT);
        assertThat(assessment.insufficient()).isFalse();
    }

    @Test
    void budgetTruncationConservativelyMarksPartial() {
        EvidenceAssessment assessment = assessor.assess(
                facts(1, 1, 0, 0, 0, 3, 0.6, true, false, "", "解释这个方法"),
                TaskPolicy.QA_DEFAULT, profile);

        assertThat(assessment.status()).isEqualTo(EvidenceStatus.PARTIAL);
        assertThat(assessment.budgetTruncated()).isTrue();
        assertThat(assessment.insufficientReasons())
                .contains(EvidenceAssessment.REASON_BUDGET_TRUNCATED);
    }

    @Test
    void projectDataQueryWithAuthorizedOverviewIsSufficient() {
        String overview = "项目数据概览（当前项目，可用于回答数量、清单与范围类问题）：项目「测试」；文献 3 篇；已审核知识 2 条。";
        EvidenceAssessment assessment = assessor.assess(
                facts(0, 0, 0, 0, 0, 0, 0d, false, false, overview, "我有多少篇文献？"),
                TaskPolicy.QA_DEFAULT, profile);

        assertThat(assessment.status()).isEqualTo(EvidenceStatus.SUFFICIENT);
        assertThat(assessment.retrievalSucceeded()).isTrue();
        assertThat(assessment.insufficient()).isFalse();
    }

    @Test
    void overviewCannotSatisfyNonDataOrAcademicQuestion() {
        String countsOverview = "项目数据概览（当前项目）：文献 3 篇";
        // 含学术词（为什么）：不能直接用概览判充分
        EvidenceAssessment academic = assessor.assess(
                facts(0, 0, 0, 0, 0, 0, 0d, false, false, countsOverview, "为什么只有 3 篇文献被录取"),
                TaskPolicy.QA_DEFAULT, profile);
        assertThat(academic.status()).isEqualTo(EvidenceStatus.INSUFFICIENT);

        // 非数量/清单类概览（单篇论文概览）不能作为 E4 业务数据证据
        String paperOverview = "当前论文概览：标题「测试」；摘要：摘要内容";
        EvidenceAssessment paper = assessor.assess(
                facts(0, 0, 0, 0, 0, 0, 0d, false, false, paperOverview, "这篇文献有多少页？"),
                TaskPolicy.QA_DEFAULT, profile);
        assertThat(paper.status()).isEqualTo(EvidenceStatus.INSUFFICIENT);
    }

    @Test
    void projectAssistanceDoesNotRequireOriginalEvidence() {
        String overview = "项目数据概览（当前项目）：文献 3 篇";
        EvidenceAssessment assessment = assessor.assess(
                facts(0, 0, 0, 0, 0, 0, 0d, false, false, overview, "当前项目进展如何"),
                projectAssistance, profile);
        assertThat(assessment.status()).isEqualTo(EvidenceStatus.SUFFICIENT);
    }

    @Test
    void selectionTextIsNotEvidenceByItself() {
        // 选区文本只作为任务上下文，不进入证据事实；无 chunk 仍为 INSUFFICIENT
        EvidenceAssessment assessment = assessor.assess(
                facts(0, 0, 0, 0, 0, 0, 0d, false, false, "", "解释选中的这段话"),
                TaskPolicy.QA_DEFAULT, profile);
        assertThat(assessment.status()).isEqualTo(EvidenceStatus.INSUFFICIENT);
    }
}
