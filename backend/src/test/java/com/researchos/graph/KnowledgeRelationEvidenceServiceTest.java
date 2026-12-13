package com.researchos.graph;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 关系证据写入：一条关系可关联多条可追溯证据，且没有来源论文时不写入。
 */
@ExtendWith(MockitoExtension.class)
class KnowledgeRelationEvidenceServiceTest {

    @Mock
    private KnowledgeSourceMapper sourceMapper;

    private KnowledgeRelationEvidenceService service;

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "unit-test");
        assistant.setCurrentNamespace("unit-test");
        TableInfoHelper.initTableInfo(assistant, KnowledgeSource.class);
    }

    @BeforeEach
    void setUp() {
        service = new KnowledgeRelationEvidenceService(sourceMapper);
    }

    @Test
    void append_shouldPersistTraceableRelationEvidence() {
        service.append(relation(), "PENDING");

        ArgumentCaptor<KnowledgeSource> captor = ArgumentCaptor.forClass(KnowledgeSource.class);
        verify(sourceMapper).insert(captor.capture());
        KnowledgeSource evidence = captor.getValue();
        assertThat(evidence.getRelationId()).isEqualTo(9L);
        assertThat(evidence.getKnowledgeId()).isNull();
        assertThat(evidence.getPaperId()).isEqualTo(3L);
        assertThat(evidence.getPageNumber()).isEqualTo(5);
        assertThat(evidence.getEvidenceType()).isEqualTo("EXPLICIT");
        assertThat(evidence.getConfidence()).isEqualByComparingTo("0.840");
        assertThat(evidence.getReviewStatus()).isEqualTo("PENDING");
    }

    @Test
    void append_shouldSupportMultipleEvidenceForSameRelation() {
        service.append(relation(), "PENDING");
        service.append(relation(), "PENDING");

        verify(sourceMapper, times(2)).insert(Mockito.any(KnowledgeSource.class));
    }

    @Test
    void append_shouldSkipWhenPaperIsMissing() {
        KnowledgeRelation relation = relation();
        relation.setPaperId(null);

        service.append(relation, "PENDING");

        verifyNoInteractions(sourceMapper);
    }

    @Test
    void deleteByRelation_shouldSoftDeleteRelationEvidence() {
        service.deleteByRelation(9L);

        verify(sourceMapper).update(isNull(), Mockito.any());
    }

    private KnowledgeRelation relation() {
        KnowledgeRelation relation = new KnowledgeRelation();
        relation.setId(9L);
        relation.setProjectId(30L);
        relation.setSourceKnowledgeId(1L);
        relation.setTargetKnowledgeId(2L);
        relation.setRelationType("EXTENDS");
        relation.setPaperId(3L);
        relation.setEvidencePage(5);
        relation.setEvidenceText("原文片段");
        relation.setJudgmentType("EXPLICIT");
        relation.setConfidence(new BigDecimal("0.840"));
        return relation;
    }
}
