package com.researchos.graph;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.researchos.audit.AuditService;
import com.researchos.common.util.JsonUtils;
import com.researchos.graph.dto.GraphVersionResponse;
import com.researchos.graph.mapper.KnowledgeGraphVersionMapper;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.graph.projection.GraphProjectionEventPublisher;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 知识图谱版本恢复的单元测试，重点覆盖「快照节点已被下架删除」时的重建路径。
 * 回归点：重建节点会拿到新 ID，恢复流程的「清理快照外节点」必须按新 ID 判断，
 * 否则会把刚重建的节点再次软删除，导致恢复后节点与关系全部丢失。
 */
@ExtendWith(MockitoExtension.class)
class KnowledgeGraphVersionServiceRestoreTest {

    private static final Long PROJECT_ID = 30L;
    private static final Long USER_ID = 1L;
    private static final String ROLE_CODE = "ADMIN";
    private static final Long VERSION_ID = 9L;
    private static final Long RECREATED_NODE_ID = 100L;

    @Mock
    private KnowledgeGraphVersionMapper versionMapper;
    @Mock
    private KnowledgeItemMapper itemMapper;
    @Mock
    private KnowledgeRelationMapper relationMapper;
    @Mock
    private ProjectAccessGuard accessGuard;
    @Mock
    private SysUserMapper userMapper;
    @Mock
    private AuditService auditService;
    @Mock
    private GraphProjectionEventPublisher eventPublisher;
    @Mock
    private GraphProjectionEventPublisher.Batch eventBatch;

    private KnowledgeGraphVersionService service;

    /** 单元测试不启动 MyBatis，需手工注册实体元数据，Lambda 条件构造器才能解析列名 */
    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "unit-test");
        assistant.setCurrentNamespace("unit-test");
        TableInfoHelper.initTableInfo(assistant, KnowledgeItem.class);
        TableInfoHelper.initTableInfo(assistant, KnowledgeRelation.class);
        TableInfoHelper.initTableInfo(assistant, KnowledgeGraphVersion.class);
    }

    @BeforeEach
    void setUp() {
        service = new KnowledgeGraphVersionService(versionMapper, itemMapper, relationMapper,
                accessGuard, userMapper, auditService, eventPublisher);
        Mockito.when(eventPublisher.batch(Mockito.anyLong())).thenReturn(eventBatch);
    }

    @Test
    void restore_shouldRecreateDeletedNodeAndKeepItAfterCleanup() {
        stubVersionMappers(snapshotJson());

        KnowledgeItem aliveNode = approvedNode(1L);
        KnowledgeItem extraNode = approvedNode(3L);
        // 节点 2 已被举报下架（软删除），恢复时应重建为新 ID
        when(itemMapper.selectById(1L)).thenReturn(aliveNode);
        when(itemMapper.selectById(2L)).thenReturn(deletedNode(2L));

        KnowledgeItem[] inserted = new KnowledgeItem[1];
        when(itemMapper.insert(Mockito.any(KnowledgeItem.class))).thenAnswer(invocation -> {
            KnowledgeItem created = invocation.getArgument(0);
            created.setId(RECREATED_NODE_ID);
            inserted[0] = created;
            return 1;
        });
        when(itemMapper.updateById(Mockito.any(KnowledgeItem.class))).thenReturn(1);
        // 第一次查询用于恢复前备份（重建节点尚不存在），第二次为恢复后的清理查询（能看到重建节点）
        when(itemMapper.selectList(Mockito.<Wrapper<KnowledgeItem>>any())).thenAnswer(invocation -> {
            List<KnowledgeItem> visible = new ArrayList<>(List.of(aliveNode, extraNode));
            if (inserted[0] != null) {
                visible.add(inserted[0]);
            }
            return visible;
        });
        when(relationMapper.selectList(Mockito.<Wrapper<KnowledgeRelation>>any())).thenReturn(List.of());
        when(relationMapper.insert(Mockito.any(KnowledgeRelation.class))).thenReturn(1);

        GraphVersionResponse backup = service.restore(PROJECT_ID, VERSION_ID, USER_ID, ROLE_CODE);

        assertThat(backup.versionNo()).isEqualTo(3);

        KnowledgeItem recreated = inserted[0];
        assertThat(recreated).isNotNull();
        assertThat(recreated.getTitle()).isEqualTo("节点B");
        assertThat(recreated.getReviewStatus()).isEqualTo("APPROVED");
        assertThat(recreated.getSourceType()).isEqualTo("GRAPH_RESTORE");
        assertThat(recreated.getProjectId()).isEqualTo(PROJECT_ID);

        ArgumentCaptor<KnowledgeItem> patchCaptor = ArgumentCaptor.forClass(KnowledgeItem.class);
        verify(itemMapper, times(2)).updateById(patchCaptor.capture());
        List<KnowledgeItem> patches = patchCaptor.getAllValues();
        List<Long> patchedIds = patches.stream().map(KnowledgeItem::getId).toList();
        // 只应更新快照内节点 1 与清理快照外节点 3，重建节点 100 不能被再次软删除
        assertThat(patchedIds).containsExactly(1L, 3L);
        assertThat(patchedIds).doesNotContain(RECREATED_NODE_ID);
        assertThat(patches.get(0).getReviewStatus()).isEqualTo("APPROVED");
        assertThat(patches.get(0).getTitle()).isEqualTo("节点A");
        assertThat(patches.get(1).getDeleted()).isEqualTo(3L);

        ArgumentCaptor<KnowledgeRelation> relationCaptor = ArgumentCaptor.forClass(KnowledgeRelation.class);
        verify(relationMapper).insert(relationCaptor.capture());
        KnowledgeRelation rebuilt = relationCaptor.getValue();
        assertThat(rebuilt.getSourceKnowledgeId()).isEqualTo(1L);
        assertThat(rebuilt.getTargetKnowledgeId()).isEqualTo(RECREATED_NODE_ID);
        assertThat(rebuilt.getRelationType()).isEqualTo("RELATED_TO");
        assertThat(rebuilt.getReviewStatus()).isEqualTo("APPROVED");
        assertThat(rebuilt.getSourceType()).isEqualTo("GRAPH_RESTORE");

        verify(auditService).record(eq(USER_ID), eq("GRAPH_VERSION_RESTORE"), eq("PROJECT"),
                eq(PROJECT_ID), anyMap());
    }

    @Test
    void restore_shouldReuseExistingNodesWithoutRecreating() {
        stubVersionMappers(snapshotJson());

        KnowledgeItem nodeA = approvedNode(1L);
        KnowledgeItem nodeB = approvedNode(2L);
        KnowledgeItem extraNode = approvedNode(3L);
        when(itemMapper.selectById(1L)).thenReturn(nodeA);
        when(itemMapper.selectById(2L)).thenReturn(nodeB);
        when(itemMapper.updateById(Mockito.any(KnowledgeItem.class))).thenReturn(1);
        when(itemMapper.selectList(Mockito.<Wrapper<KnowledgeItem>>any()))
                .thenReturn(List.of(nodeA, nodeB, extraNode));
        when(relationMapper.selectList(Mockito.<Wrapper<KnowledgeRelation>>any())).thenReturn(List.of());
        when(relationMapper.insert(Mockito.any(KnowledgeRelation.class))).thenReturn(1);

        service.restore(PROJECT_ID, VERSION_ID, USER_ID, ROLE_CODE);

        // 快照节点均存活时不重建任何节点
        verify(itemMapper, never()).insert(Mockito.any(KnowledgeItem.class));

        ArgumentCaptor<KnowledgeItem> patchCaptor = ArgumentCaptor.forClass(KnowledgeItem.class);
        verify(itemMapper, times(3)).updateById(patchCaptor.capture());
        assertThat(patchCaptor.getAllValues().stream().map(KnowledgeItem::getId).toList())
                .containsExactly(1L, 2L, 3L);
        assertThat(patchCaptor.getAllValues().get(2).getDeleted()).isEqualTo(3L);

        ArgumentCaptor<KnowledgeRelation> relationCaptor = ArgumentCaptor.forClass(KnowledgeRelation.class);
        verify(relationMapper).insert(relationCaptor.capture());
        assertThat(relationCaptor.getValue().getSourceKnowledgeId()).isEqualTo(1L);
        assertThat(relationCaptor.getValue().getTargetKnowledgeId()).isEqualTo(2L);
    }

    /** 目标版本（快照）与其后续备份版本的 Mapper 桩 */
    private void stubVersionMappers(String snapshot) {
        when(versionMapper.selectById(VERSION_ID))
                .thenReturn(version(VERSION_ID, 2, snapshot));
        when(versionMapper.selectOne(Mockito.<Wrapper<KnowledgeGraphVersion>>any()))
                .thenReturn(version(8L, 2, "{}"));
        when(versionMapper.insert(Mockito.any(KnowledgeGraphVersion.class))).thenAnswer(invocation -> {
            KnowledgeGraphVersion row = invocation.getArgument(0);
            row.setId(20L);
            return 1;
        });
    }

    private KnowledgeGraphVersion version(Long id, Integer versionNo, String snapshot) {
        KnowledgeGraphVersion version = new KnowledgeGraphVersion();
        version.setId(id);
        version.setProjectId(PROJECT_ID);
        version.setVersionNo(versionNo);
        version.setSnapshot(snapshot);
        version.setDeleted(0L);
        return version;
    }

    /** 快照包含节点 1、2 与关系 1→2 */
    private String snapshotJson() {
        Map<String, Object> nodeA = new LinkedHashMap<>();
        nodeA.put("id", 1L);
        nodeA.put("title", "节点A");
        nodeA.put("content", "节点A内容");
        nodeA.put("knowledgeType", "CONCEPT");

        Map<String, Object> nodeB = new LinkedHashMap<>();
        nodeB.put("id", 2L);
        nodeB.put("title", "节点B");
        nodeB.put("content", "节点B内容");
        nodeB.put("knowledgeType", "CONCEPT");

        Map<String, Object> edge = new LinkedHashMap<>();
        edge.put("sourceId", 1L);
        edge.put("targetId", 2L);
        edge.put("relationType", "RELATED_TO");
        edge.put("label", "A关联B");

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("nodes", List.of(nodeA, nodeB));
        snapshot.put("edges", List.of(edge));
        return JsonUtils.toJson(snapshot);
    }

    private KnowledgeItem approvedNode(Long id) {
        KnowledgeItem item = new KnowledgeItem();
        item.setId(id);
        item.setProjectId(PROJECT_ID);
        item.setTitle("节点A");
        item.setReviewStatus("APPROVED");
        item.setDeleted(0L);
        return item;
    }

    private KnowledgeItem deletedNode(Long id) {
        KnowledgeItem item = approvedNode(id);
        item.setTitle("节点B");
        // 下架时 deleted 记录节点自身 ID 作为墓碑标记
        item.setDeleted(id);
        return item;
    }
}
