package com.researchos.papergraph;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.literature.PaperService;
import com.researchos.papergraph.PaperGraphDiff.Snapshot;
import com.researchos.papergraph.dto.PaperGraphDetailResponse;
import com.researchos.papergraph.dto.PaperGraphNodeRequest;
import com.researchos.papergraph.mapper.PaperGraphChangeLogMapper;
import com.researchos.papergraph.mapper.PaperGraphDraftMapper;
import com.researchos.papergraph.mapper.PaperGraphEvidenceMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalEvidenceMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalNodeMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalRelationMapper;
import com.researchos.papergraph.mapper.PaperGraphNodeMapper;
import com.researchos.papergraph.mapper.PaperGraphRelationMapper;
import com.researchos.project.ProjectAccessGuard;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 阶段 4 审核与正式图谱保护：整图审核通过生成正式图谱、非法草稿被拒绝、
 * 草稿编辑不触碰正式图谱、正式图谱编辑自动保存并写修改记录。
 */
@ExtendWith(MockitoExtension.class)
class PaperGraphReviewServiceTest {

    private static final Long PROJECT_ID = 10L;
    private static final Long PAPER_ID = 20L;
    private static final Long USER_ID = 1L;
    private static final String ROLE = "ADMIN";
    private static final Long DRAFT_ID = 1L;
    private static final Long FORMAL_ID = 500L;

    @Mock
    private ProjectAccessGuard accessGuard;
    @Mock
    private PaperService paperService;
    @Mock
    private PaperGraphDraftMapper draftMapper;
    @Mock
    private PaperGraphNodeMapper nodeMapper;
    @Mock
    private PaperGraphRelationMapper relationMapper;
    @Mock
    private PaperGraphEvidenceMapper evidenceMapper;
    @Mock
    private PaperGraphFormalMapper formalMapper;
    @Mock
    private PaperGraphFormalNodeMapper formalNodeMapper;
    @Mock
    private PaperGraphFormalRelationMapper formalRelationMapper;
    @Mock
    private PaperGraphFormalEvidenceMapper formalEvidenceMapper;
    @Mock
    private PaperGraphChangeLogMapper changeLogMapper;
    @Mock
    private AuditService auditService;
    @Mock
    private com.researchos.projectgraph.service.ProjectGraphUpdateService projectGraphUpdateService;
    @Mock
    private com.researchos.crosspaper.CrossPaperMatchService crossPaperMatchService;

    private PaperGraphReviewService service;

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "unit-test");
        assistant.setCurrentNamespace("unit-test");
        TableInfoHelper.initTableInfo(assistant, PaperGraphDraft.class);
        TableInfoHelper.initTableInfo(assistant, PaperGraphNode.class);
        TableInfoHelper.initTableInfo(assistant, PaperGraphRelation.class);
        TableInfoHelper.initTableInfo(assistant, PaperGraphEvidence.class);
        TableInfoHelper.initTableInfo(assistant, PaperGraphFormal.class);
        TableInfoHelper.initTableInfo(assistant, PaperGraphFormalNode.class);
        TableInfoHelper.initTableInfo(assistant, PaperGraphFormalRelation.class);
        TableInfoHelper.initTableInfo(assistant, PaperGraphFormalEvidence.class);
        TableInfoHelper.initTableInfo(assistant, PaperGraphChangeLog.class);
    }

    @BeforeEach
    void setUp() {
        service = new PaperGraphReviewService(accessGuard, paperService, draftMapper, nodeMapper,
                relationMapper, evidenceMapper, formalMapper, formalNodeMapper, formalRelationMapper,
                formalEvidenceMapper, changeLogMapper, auditService, projectGraphUpdateService,
                crossPaperMatchService);
    }

    @Test
    void approveDraft_shouldCreateFormalGraphAndLogChange() {
        Snapshot graph = PaperGraphReviewValidatorTest.validSnapshot();
        PaperGraphDraft draft = draft("DRAFT");
        when(draftMapper.selectById(DRAFT_ID)).thenReturn(draft);
        when(nodeMapper.selectList(any())).thenReturn(toDraftNodes(graph));
        when(relationMapper.selectList(any())).thenReturn(toDraftRelations(graph));
        when(evidenceMapper.selectList(any())).thenReturn(toDraftEvidence(graph));
        when(formalMapper.selectList(any())).thenReturn(List.of());

        PaperGraphFormal[] createdFormal = new PaperGraphFormal[1];
        List<PaperGraphFormalNode> createdNodes = new ArrayList<>();
        List<PaperGraphFormalRelation> createdRelations = new ArrayList<>();
        List<PaperGraphFormalEvidence> createdEvidence = new ArrayList<>();
        AtomicLong nodeSeq = new AtomicLong(600L);
        AtomicLong relationSeq = new AtomicLong(700L);
        AtomicLong evidenceSeq = new AtomicLong(800L);
        when(formalMapper.insert(any(PaperGraphFormal.class))).thenAnswer(invocation -> {
            PaperGraphFormal row = invocation.getArgument(0);
            row.setId(FORMAL_ID);
            createdFormal[0] = row;
            return 1;
        });
        when(formalMapper.selectById(FORMAL_ID)).thenAnswer(invocation -> createdFormal[0]);
        when(formalNodeMapper.insert(any(PaperGraphFormalNode.class))).thenAnswer(invocation -> {
            PaperGraphFormalNode row = invocation.getArgument(0);
            row.setId(nodeSeq.getAndIncrement());
            createdNodes.add(row);
            return 1;
        });
        when(formalRelationMapper.insert(any(PaperGraphFormalRelation.class))).thenAnswer(invocation -> {
            PaperGraphFormalRelation row = invocation.getArgument(0);
            row.setId(relationSeq.getAndIncrement());
            createdRelations.add(row);
            return 1;
        });
        when(formalEvidenceMapper.insert(any(PaperGraphFormalEvidence.class))).thenAnswer(invocation -> {
            PaperGraphFormalEvidence row = invocation.getArgument(0);
            row.setId(evidenceSeq.getAndIncrement());
            createdEvidence.add(row);
            return 1;
        });
        when(formalNodeMapper.selectList(any())).thenReturn(createdNodes);
        when(formalRelationMapper.selectList(any())).thenReturn(createdRelations);
        when(formalEvidenceMapper.selectList(any())).thenReturn(createdEvidence);

        PaperGraphDetailResponse response = service.approveDraft(PROJECT_ID, DRAFT_ID, USER_ID, ROLE, "人工核对完成");

        assertThat(response.scope()).isEqualTo(PaperGraphReviewService.SCOPE_FORMAL);
        assertThat(response.formalId()).isEqualTo(FORMAL_ID);
        assertThat(response.revision()).isEqualTo(1);
        assertThat(response.nodeCount()).isEqualTo(graph.nodes().size());
        assertThat(response.relationCount()).isEqualTo(graph.relations().size());
        assertThat(response.evidenceCount()).isEqualTo(graph.evidence().size());
        assertThat(createdNodes).allMatch(node -> node.getOriginNodeId() != null);
        assertThat(createdRelations).allMatch(relation -> relation.getOriginRelationId() != null);
        assertThat(createdEvidence).allMatch(evidence -> evidence.getOriginEvidenceId() != null);

        ArgumentCaptor<PaperGraphChangeLog> logCaptor = ArgumentCaptor.forClass(PaperGraphChangeLog.class);
        verify(changeLogMapper).insert(logCaptor.capture());
        assertThat(logCaptor.getValue().getTargetScope()).isEqualTo(PaperGraphReviewService.SCOPE_FORMAL);
        assertThat(logCaptor.getValue().getAction()).isEqualTo("APPROVE");
        assertThat(logCaptor.getValue().getActorId()).isEqualTo(USER_ID);
        assertThat(logCaptor.getValue().getSummary()).contains("人工核对完成");
        verify(auditService).record(anyLong(), any(), any(), anyLong(), any());
    }

    @Test
    void approveDraft_shouldClearPendingConfirmationOnFormalGraph() {
        Snapshot graph = PaperGraphReviewValidatorTest.validSnapshot();
        PaperGraphDraft draft = draft("DRAFT");
        when(draftMapper.selectById(DRAFT_ID)).thenReturn(draft);
        List<PaperGraphNode> draftNodes = toDraftNodes(graph);
        draftNodes.stream().filter(node -> node.getId() == 11L)
                .forEach(node -> node.setNeedsConfirmation(1));
        List<PaperGraphRelation> draftRelations = toDraftRelations(graph);
        draftRelations.stream().filter(relation -> relation.getId() == 201L)
                .forEach(relation -> relation.setNeedsConfirmation(1));
        List<PaperGraphEvidence> draftEvidence = toDraftEvidence(graph);
        draftEvidence.stream().filter(evidence -> evidence.getId() == 301L)
                .forEach(evidence -> evidence.setNeedsConfirmation(1));
        when(nodeMapper.selectList(any())).thenReturn(draftNodes);
        when(relationMapper.selectList(any())).thenReturn(draftRelations);
        when(evidenceMapper.selectList(any())).thenReturn(draftEvidence);
        when(formalMapper.selectList(any())).thenReturn(List.of());

        PaperGraphFormal[] createdFormal = new PaperGraphFormal[1];
        List<PaperGraphFormalNode> createdNodes = new ArrayList<>();
        List<PaperGraphFormalRelation> createdRelations = new ArrayList<>();
        List<PaperGraphFormalEvidence> createdEvidence = new ArrayList<>();
        AtomicLong nodeSeq = new AtomicLong(600L);
        AtomicLong relationSeq = new AtomicLong(700L);
        AtomicLong evidenceSeq = new AtomicLong(800L);
        when(formalMapper.insert(any(PaperGraphFormal.class))).thenAnswer(invocation -> {
            PaperGraphFormal row = invocation.getArgument(0);
            row.setId(FORMAL_ID);
            createdFormal[0] = row;
            return 1;
        });
        when(formalMapper.selectById(FORMAL_ID)).thenAnswer(invocation -> createdFormal[0]);
        when(formalNodeMapper.insert(any(PaperGraphFormalNode.class))).thenAnswer(invocation -> {
            PaperGraphFormalNode row = invocation.getArgument(0);
            row.setId(nodeSeq.getAndIncrement());
            createdNodes.add(row);
            return 1;
        });
        when(formalRelationMapper.insert(any(PaperGraphFormalRelation.class))).thenAnswer(invocation -> {
            PaperGraphFormalRelation row = invocation.getArgument(0);
            row.setId(relationSeq.getAndIncrement());
            createdRelations.add(row);
            return 1;
        });
        when(formalEvidenceMapper.insert(any(PaperGraphFormalEvidence.class))).thenAnswer(invocation -> {
            PaperGraphFormalEvidence row = invocation.getArgument(0);
            row.setId(evidenceSeq.getAndIncrement());
            createdEvidence.add(row);
            return 1;
        });
        when(formalNodeMapper.selectList(any())).thenReturn(createdNodes);
        when(formalRelationMapper.selectList(any())).thenReturn(createdRelations);
        when(formalEvidenceMapper.selectList(any())).thenReturn(createdEvidence);

        PaperGraphDetailResponse response = service.approveDraft(PROJECT_ID, DRAFT_ID, USER_ID, ROLE, null);

        assertThat(response.nodes()).noneMatch(PaperGraphDetailResponse.NodeItem::needsConfirmation);
        assertThat(response.relations()).noneMatch(PaperGraphDetailResponse.RelationItem::needsConfirmation);
        assertThat(response.evidence()).noneMatch(PaperGraphDetailResponse.EvidenceItem::needsConfirmation);
        ArgumentCaptor<PaperGraphChangeLog> logCaptor = ArgumentCaptor.forClass(PaperGraphChangeLog.class);
        verify(changeLogMapper).insert(logCaptor.capture());
        assertThat(logCaptor.getValue().getSummary()).contains("清除 3 项待确认标注");
    }

    @Test
    void approveDraft_shouldRejectInvalidGraphWithoutTouchingFormal() {
        Snapshot broken = new Snapshot(
                PaperGraphReviewValidatorTest.validSnapshot().nodes().stream()
                        .filter(node -> !(node.id() == 12L)).toList(),
                PaperGraphReviewValidatorTest.validSnapshot().relations(),
                PaperGraphReviewValidatorTest.validSnapshot().evidence());
        when(draftMapper.selectById(DRAFT_ID)).thenReturn(draft("DRAFT"));
        when(nodeMapper.selectList(any())).thenReturn(toDraftNodes(broken));
        when(relationMapper.selectList(any())).thenReturn(toDraftRelations(broken));
        when(evidenceMapper.selectList(any())).thenReturn(toDraftEvidence(broken));

        assertThatThrownBy(() -> service.approveDraft(PROJECT_ID, DRAFT_ID, USER_ID, ROLE, null))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getResultCode())
                        .isEqualTo(ResultCode.BUSINESS_RULE_VIOLATION));
        verify(formalMapper, never()).insert(any(PaperGraphFormal.class));
    }

    @Test
    void updateDraftNode_shouldOnlyModifyDraftAndLogDraftChange() {
        Snapshot graph = PaperGraphReviewValidatorTest.validSnapshot();
        when(draftMapper.selectById(DRAFT_ID)).thenReturn(draft("DRAFT"));
        List<PaperGraphNode> draftNodes = toDraftNodes(graph);
        when(nodeMapper.selectList(any())).thenReturn(draftNodes);
        PaperGraphNode target = draftNodes.stream().filter(node -> node.getId() == 11L).findFirst().orElseThrow();
        when(nodeMapper.selectById(11L)).thenReturn(target);

        PaperGraphNodeRequest request = new PaperGraphNodeRequest(null, null, null, "核心方法（已修订）",
                "新摘要", "新内容", null, null, Map.of("steps", List.of("步骤一", "步骤二")),
                false, null);

        PaperGraphDetailResponse.NodeItem item = service.updateDraftNode(PROJECT_ID, DRAFT_ID, 11L,
                USER_ID, ROLE, request);

        assertThat(item.title()).isEqualTo("核心方法（已修订）");
        assertThat(item.attributes()).containsEntry("steps", List.of("步骤一", "步骤二"));
        verify(nodeMapper).updateById(target);
        verify(formalMapper, never()).insert(any(PaperGraphFormal.class));
        verify(formalNodeMapper, never()).insert(any(PaperGraphFormalNode.class));

        ArgumentCaptor<PaperGraphChangeLog> captor = ArgumentCaptor.forClass(PaperGraphChangeLog.class);
        verify(changeLogMapper).insert(captor.capture());
        assertThat(captor.getValue().getTargetScope()).isEqualTo(PaperGraphReviewService.SCOPE_DRAFT);
        assertThat(captor.getValue().getTargetType()).isEqualTo("NODE");
        assertThat(captor.getValue().getAction()).isEqualTo("UPDATE");
        assertThat(captor.getValue().getBeforeJson()).contains("核心方法");
        assertThat(captor.getValue().getAfterJson()).contains("核心方法（已修订）");
    }

    @Test
    void updateFormalNode_shouldAutoSaveAndRecordBeforeAfter() {
        PaperGraphFormal formal = formal();
        Snapshot graph = PaperGraphReviewValidatorTest.validSnapshot();
        List<PaperGraphFormalNode> formalNodes = toFormalNodes(graph);
        PaperGraphFormalNode target = formalNodes.stream().filter(node -> node.getId() == 11L).findFirst().orElseThrow();
        when(formalMapper.selectList(any())).thenReturn(List.of(formal));
        when(formalNodeMapper.selectById(11L)).thenReturn(target);
        when(formalNodeMapper.selectList(any())).thenReturn(formalNodes);

        PaperGraphNodeRequest request = new PaperGraphNodeRequest(null, null, null, "核心方法（正式修订）",
                null, null, null, null, Map.of("steps", List.of("步骤一")), null, null);

        PaperGraphDetailResponse.NodeItem item = service.updateFormalNode(PROJECT_ID, PAPER_ID, 11L,
                USER_ID, ROLE, request);

        assertThat(item.title()).isEqualTo("核心方法（正式修订）");
        verify(formalNodeMapper).updateById(target);
        verify(draftMapper, never()).updateById(any(PaperGraphDraft.class));
        ArgumentCaptor<PaperGraphChangeLog> captor = ArgumentCaptor.forClass(PaperGraphChangeLog.class);
        verify(changeLogMapper).insert(captor.capture());
        assertThat(captor.getValue().getTargetScope()).isEqualTo(PaperGraphReviewService.SCOPE_FORMAL);
        assertThat(captor.getValue().getFormalId()).isEqualTo(FORMAL_ID);
        assertThat(captor.getValue().getAction()).isEqualTo("UPDATE");
        assertThat(captor.getValue().getBeforeJson()).contains("核心方法");
        assertThat(captor.getValue().getAfterJson()).contains("核心方法（正式修订）");
    }

    @Test
    void updateFormalNode_shouldAlwaysClearNeedsConfirmation() {
        PaperGraphFormal formal = formal();
        Snapshot graph = PaperGraphReviewValidatorTest.validSnapshot();
        List<PaperGraphFormalNode> formalNodes = toFormalNodes(graph);
        PaperGraphFormalNode target = formalNodes.stream().filter(node -> node.getId() == 11L)
                .findFirst().orElseThrow();
        target.setNeedsConfirmation(1);
        when(formalMapper.selectList(any())).thenReturn(List.of(formal));
        when(formalNodeMapper.selectById(11L)).thenReturn(target);
        when(formalNodeMapper.selectList(any())).thenReturn(formalNodes);

        PaperGraphNodeRequest request = new PaperGraphNodeRequest(null, null, null, "核心方法",
                null, null, null, null, null, true, null);
        PaperGraphDetailResponse.NodeItem item = service.updateFormalNode(PROJECT_ID, PAPER_ID, 11L,
                USER_ID, ROLE, request);

        assertThat(item.needsConfirmation()).isFalse();
        assertThat(target.getNeedsConfirmation()).isZero();
    }

    private PaperGraphDraft draft(String status) {
        PaperGraphDraft draft = new PaperGraphDraft();
        draft.setId(DRAFT_ID);
        draft.setProjectId(PROJECT_ID);
        draft.setPaperId(PAPER_ID);
        draft.setStatus(status);
        draft.setCurrentStage("COMPLETED");
        draft.setEditedByUser(0);
        draft.setDeleted(0L);
        return draft;
    }

    private PaperGraphFormal formal() {
        PaperGraphFormal formal = new PaperGraphFormal();
        formal.setId(FORMAL_ID);
        formal.setProjectId(PROJECT_ID);
        formal.setPaperId(PAPER_ID);
        formal.setRevision(1);
        formal.setStatus("ACTIVE");
        formal.setDeleted(0L);
        return formal;
    }

    private List<PaperGraphNode> toDraftNodes(Snapshot snapshot) {
        List<PaperGraphNode> nodes = new ArrayList<>();
        for (var item : snapshot.nodes()) {
            PaperGraphNode node = new PaperGraphNode();
            node.setId(item.id());
            node.setDraftId(DRAFT_ID);
            node.setProjectId(PROJECT_ID);
            node.setPaperId(PAPER_ID);
            node.setParentId(item.parentId());
            node.setBoard(item.board());
            node.setKnowledgeType(item.knowledgeType());
            node.setTitle(item.title());
            node.setSummary(item.summary());
            node.setContent(item.content());
            node.setClaimNature(item.claimNature());
            node.setMethodNature(item.methodNature());
            node.setAttributesJson(item.attributesJson());
            node.setNeedsConfirmation(item.needsConfirmation() ? 1 : 0);
            node.setSortOrder(item.sortOrder());
            node.setDeleted(0L);
            nodes.add(node);
        }
        return nodes;
    }

    private List<PaperGraphRelation> toDraftRelations(Snapshot snapshot) {
        List<PaperGraphRelation> relations = new ArrayList<>();
        for (var item : snapshot.relations()) {
            PaperGraphRelation relation = new PaperGraphRelation();
            relation.setId(item.id());
            relation.setDraftId(DRAFT_ID);
            relation.setProjectId(PROJECT_ID);
            relation.setPaperId(PAPER_ID);
            relation.setSourceNodeId(item.sourceNodeId());
            relation.setTargetNodeId(item.targetNodeId());
            relation.setRelationKind(item.relationKind());
            relation.setRelationType(item.relationType());
            relation.setLabel(item.label());
            relation.setDescription(item.description());
            relation.setEvidenceNature(item.evidenceNature());
            relation.setNeedsConfirmation(item.needsConfirmation() ? 1 : 0);
            relation.setDeleted(0L);
            relations.add(relation);
        }
        return relations;
    }

    private List<PaperGraphEvidence> toDraftEvidence(Snapshot snapshot) {
        List<PaperGraphEvidence> evidence = new ArrayList<>();
        for (var item : snapshot.evidence()) {
            PaperGraphEvidence row = new PaperGraphEvidence();
            row.setId(item.id());
            row.setDraftId(DRAFT_ID);
            row.setProjectId(PROJECT_ID);
            row.setPaperId(PAPER_ID);
            row.setNodeId(item.nodeId());
            row.setRelationId(item.relationId());
            row.setEvidenceNature(item.evidenceNature());
            row.setSourceKind(item.sourceKind());
            row.setPageNumber(item.pageNumber());
            row.setSection(item.section());
            row.setEvidenceText(item.evidenceText());
            row.setReasoning(item.reasoning());
            row.setEvidenceLevel(item.evidenceLevel());
            row.setNeedsConfirmation(item.needsConfirmation() ? 1 : 0);
            row.setDeleted(0L);
            evidence.add(row);
        }
        return evidence;
    }

    private List<PaperGraphFormalNode> toFormalNodes(Snapshot snapshot) {
        List<PaperGraphFormalNode> nodes = new ArrayList<>();
        for (var item : snapshot.nodes()) {
            PaperGraphFormalNode node = new PaperGraphFormalNode();
            node.setId(item.id());
            node.setFormalId(FORMAL_ID);
            node.setProjectId(PROJECT_ID);
            node.setPaperId(PAPER_ID);
            node.setParentId(item.parentId());
            node.setBoard(item.board());
            node.setKnowledgeType(item.knowledgeType());
            node.setTitle(item.title());
            node.setSummary(item.summary());
            node.setContent(item.content());
            node.setClaimNature(item.claimNature());
            node.setMethodNature(item.methodNature());
            node.setAttributesJson(item.attributesJson());
            node.setNeedsConfirmation(item.needsConfirmation() ? 1 : 0);
            node.setSortOrder(item.sortOrder());
            node.setDeleted(0L);
            nodes.add(node);
        }
        return nodes;
    }
}
