package com.researchos.graph;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.knowledge.KnowledgeEvidenceTypes;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import org.springframework.stereotype.Service;

/**
 * 知识关系的原文证据写入。
 *
 * <p>关系表上的 evidenceText / evidencePage / evidenceChunkId 是主证据的快照，
 * 统一证据表保存可追溯的多条证据：一条关系可关联多条证据，证据必须能追溯到来源论文。
 * 关系删除时同步软删除其证据，避免留下无归属记录。</p>
 */
@Service
public class KnowledgeRelationEvidenceService {

    private final KnowledgeSourceMapper sourceMapper;

    public KnowledgeRelationEvidenceService(KnowledgeSourceMapper sourceMapper) {
        this.sourceMapper = sourceMapper;
    }

    /**
     * 追加一条关系证据。没有来源论文时不写入（证据必须可追溯到论文），
     * reviewStatus 由调用方按来源决定：AI 生成 PENDING，人工提供 APPROVED。
     */
    public void append(KnowledgeRelation relation, String reviewStatus) {
        if (relation == null || relation.getId() == null || relation.getPaperId() == null) {
            return;
        }
        KnowledgeSource evidence = new KnowledgeSource();
        evidence.setRelationId(relation.getId());
        evidence.setPaperId(relation.getPaperId());
        evidence.setChunkId(relation.getEvidenceChunkId());
        evidence.setPageNumber(relation.getEvidencePage());
        evidence.setEvidenceType(KnowledgeEvidenceTypes.normalizeEvidence(relation.getJudgmentType()));
        evidence.setEvidenceText(relation.getEvidenceText());
        evidence.setConfidence(relation.getConfidence());
        evidence.setReviewStatus(reviewStatus);
        sourceMapper.insert(evidence);
    }

    /** 关系删除时同步软删除其证据 */
    public void deleteByRelation(Long relationId) {
        if (relationId == null) {
            return;
        }
        sourceMapper.update(null, new LambdaUpdateWrapper<KnowledgeSource>()
                .eq(KnowledgeSource::getRelationId, relationId)
                .eq(KnowledgeSource::getDeleted, 0L)
                .set(KnowledgeSource::getDeleted, relationId));
    }
}
