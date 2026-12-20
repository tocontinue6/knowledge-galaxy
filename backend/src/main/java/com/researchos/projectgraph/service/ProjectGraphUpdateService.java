package com.researchos.projectgraph.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.papergraph.PaperGraphFormal;
import com.researchos.papergraph.PaperGraphFormalNode;
import com.researchos.papergraph.PaperGraphFormalRelation;
import com.researchos.papergraph.mapper.PaperGraphFormalMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalNodeMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalRelationMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.projectgraph.dto.ProjectGraphDtos;
import com.researchos.projectgraph.mapper.ProjectGraphMapper;
import com.researchos.projectgraph.mapper.ProjectGraphNodeMapper;
import com.researchos.projectgraph.mapper.ProjectGraphUpdateSuggestionMapper;
import com.researchos.projectgraph.mapper.ProjectGraphVersionMapper;
import com.researchos.projectgraph.mapper.ProjectGraphVersionPaperMapper;
import com.researchos.projectgraph.model.ProjectGraph;
import com.researchos.projectgraph.model.ProjectGraphNode;
import com.researchos.projectgraph.model.ProjectGraphUpdateSuggestion;
import com.researchos.projectgraph.model.ProjectGraphVersion;
import com.researchos.projectgraph.model.ProjectGraphVersionPaper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 新增可用论文的图谱更新建议：只提示，不自动重建。 */
@Service
public class ProjectGraphUpdateService {

    private static final Logger log = LoggerFactory.getLogger(ProjectGraphUpdateService.class);

    private final ProjectAccessGuard accessGuard;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperGraphFormalMapper formalMapper;
    private final PaperGraphFormalNodeMapper formalNodeMapper;
    private final PaperGraphFormalRelationMapper formalRelationMapper;
    private final ProjectGraphMapper graphMapper;
    private final ProjectGraphVersionMapper versionMapper;
    private final ProjectGraphVersionPaperMapper versionPaperMapper;
    private final ProjectGraphNodeMapper nodeMapper;
    private final ProjectGraphUpdateSuggestionMapper suggestionMapper;
    private final ProjectGraphQueryService queryService;

    public ProjectGraphUpdateService(ProjectAccessGuard accessGuard,
                                     ProjectPaperMapper projectPaperMapper,
                                     PaperGraphFormalMapper formalMapper,
                                     PaperGraphFormalNodeMapper formalNodeMapper,
                                     PaperGraphFormalRelationMapper formalRelationMapper,
                                     ProjectGraphMapper graphMapper,
                                     ProjectGraphVersionMapper versionMapper,
                                     ProjectGraphVersionPaperMapper versionPaperMapper,
                                     ProjectGraphNodeMapper nodeMapper,
                                     ProjectGraphUpdateSuggestionMapper suggestionMapper,
                                     ProjectGraphQueryService queryService) {
        this.accessGuard = accessGuard;
        this.projectPaperMapper = projectPaperMapper;
        this.formalMapper = formalMapper;
        this.formalNodeMapper = formalNodeMapper;
        this.formalRelationMapper = formalRelationMapper;
        this.graphMapper = graphMapper;
        this.versionMapper = versionMapper;
        this.versionPaperMapper = versionPaperMapper;
        this.nodeMapper = nodeMapper;
        this.suggestionMapper = suggestionMapper;
        this.queryService = queryService;
    }

    /** 单篇正式图谱审核通过后刷新更新建议；失败只记日志，不影响审核主流程。 */
    public void onFormalApproved(Long projectId, Long paperId) {
        try {
            refresh(projectId);
        } catch (RuntimeException ex) {
            log.warn("刷新项目图谱更新建议失败 projectId={} paperId={}: {}", projectId, paperId, ex.getMessage());
        }
    }

    public void refresh(Long projectId) {
        ProjectGraph graph = queryService.findGraph(projectId);
        if (graph == null || graph.getCurrentPublishedVersionId() == null) {
            return;
        }
        ProjectGraphVersion published = versionMapper.selectById(graph.getCurrentPublishedVersionId());
        if (published == null || !"PUBLISHED".equals(published.getStatus())) {
            return;
        }
        Set<Long> publishedPaperIds = new HashSet<>();
        for (ProjectGraphVersionPaper row : versionPaperMapper.selectList(
                new LambdaQueryWrapper<ProjectGraphVersionPaper>()
                        .eq(ProjectGraphVersionPaper::getVersionId, published.getId()))) {
            publishedPaperIds.add(row.getPaperId());
        }
        List<Long> projectPaperIds = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                        .eq(ProjectPaper::getProjectId, projectId)
                        .eq(ProjectPaper::getDeleted, 0L))
                .stream().map(ProjectPaper::getPaperId).filter(java.util.Objects::nonNull).distinct().toList();
        if (projectPaperIds.isEmpty()) {
            clearSuggestion(graph);
            return;
        }
        Map<Long, PaperGraphFormal> formalByPaper = new LinkedHashMap<>();
        for (PaperGraphFormal formal : formalMapper.selectList(new LambdaQueryWrapper<PaperGraphFormal>()
                .eq(PaperGraphFormal::getProjectId, projectId)
                .eq(PaperGraphFormal::getStatus, "ACTIVE")
                .eq(PaperGraphFormal::getDeleted, 0L)
                .in(PaperGraphFormal::getPaperId, projectPaperIds)
                .orderByAsc(PaperGraphFormal::getId))) {
            formalByPaper.putIfAbsent(formal.getPaperId(), formal);
        }
        List<Long> newPaperIds = new ArrayList<>();
        for (Long paperId : projectPaperIds) {
            if (formalByPaper.containsKey(paperId) && !publishedPaperIds.contains(paperId)) {
                newPaperIds.add(paperId);
            }
        }
        if (newPaperIds.isEmpty()) {
            clearSuggestion(graph);
            return;
        }
        Set<String> publishedKeys = new HashSet<>();
        for (ProjectGraphNode node : nodeMapper.selectList(new LambdaQueryWrapper<ProjectGraphNode>()
                .eq(ProjectGraphNode::getVersionId, published.getId())
                .eq(ProjectGraphNode::getDeleted, 0L)
                .ne(ProjectGraphNode::getReviewStatus, "REJECTED"))) {
            publishedKeys.add(node.getNodeType() + "|" + node.getNormalizedName());
        }
        int matched = 0;
        int newEntities = 0;
        int newRelations = 0;
        for (Long paperId : newPaperIds) {
            PaperGraphFormal formal = formalByPaper.get(paperId);
            for (PaperGraphFormalNode node : formalNodeMapper.selectList(
                    new LambdaQueryWrapper<PaperGraphFormalNode>()
                            .eq(PaperGraphFormalNode::getFormalId, formal.getId())
                            .eq(PaperGraphFormalNode::getDeleted, 0L))) {
                String normalized = normalize(node.getTitle());
                String key = node.getKnowledgeType() + "|" + normalized;
                if (publishedKeys.contains(key)) {
                    matched++;
                } else {
                    newEntities++;
                }
            }
            newRelations += Math.toIntExact(formalRelationMapper.selectCount(
                    new LambdaQueryWrapper<PaperGraphFormalRelation>()
                            .eq(PaperGraphFormalRelation::getFormalId, formal.getId())
                            .eq(PaperGraphFormalRelation::getDeleted, 0L)));
        }
        String idsJson = JsonUtils.toJson(newPaperIds);
        ProjectGraphUpdateSuggestion existing = suggestionMapper.selectOne(
                new LambdaQueryWrapper<ProjectGraphUpdateSuggestion>()
                        .eq(ProjectGraphUpdateSuggestion::getGraphId, graph.getId())
                        .eq(ProjectGraphUpdateSuggestion::getBasedVersionId, published.getId())
                        .eq(ProjectGraphUpdateSuggestion::getStatus, "UPDATE_AVAILABLE")
                        .orderByDesc(ProjectGraphUpdateSuggestion::getId)
                        .last("LIMIT 1"));
        LocalDateTime now = LocalDateTime.now();
        if (existing == null) {
            ProjectGraphUpdateSuggestion row = new ProjectGraphUpdateSuggestion();
            row.setGraphId(graph.getId());
            row.setProjectId(projectId);
            row.setBasedVersionId(published.getId());
            row.setNewPaperIds(idsJson);
            row.setMatchedEntityCount(matched);
            row.setNewEntityCount(newEntities);
            row.setNewRelationCount(newRelations);
            row.setStatus("UPDATE_AVAILABLE");
            suggestionMapper.insert(row);
        } else {
            existing.setNewPaperIds(idsJson);
            existing.setMatchedEntityCount(matched);
            existing.setNewEntityCount(newEntities);
            existing.setNewRelationCount(newRelations);
            existing.setUpdatedAt(now);
            suggestionMapper.updateById(existing);
        }
        ProjectGraph patch = new ProjectGraph();
        patch.setId(graph.getId());
        patch.setUpdateStatus("UPDATE_AVAILABLE");
        patch.setUpdatedAt(now);
        graphMapper.updateById(patch);
    }

    private void clearSuggestion(ProjectGraph graph) {
        ProjectGraph patch = new ProjectGraph();
        patch.setId(graph.getId());
        patch.setUpdateStatus("NO_UPDATE");
        graphMapper.updateById(patch);
        for (ProjectGraphUpdateSuggestion suggestion : suggestionMapper.selectList(
                new LambdaQueryWrapper<ProjectGraphUpdateSuggestion>()
                        .eq(ProjectGraphUpdateSuggestion::getGraphId, graph.getId())
                        .eq(ProjectGraphUpdateSuggestion::getStatus, "UPDATE_AVAILABLE"))) {
            suggestion.setStatus("DISMISSED");
            suggestion.setUpdatedAt(LocalDateTime.now());
            suggestionMapper.updateById(suggestion);
        }
    }

    public ProjectGraphDtos.UpdateSuggestionResponse dismiss(Long projectId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        ProjectGraph graph = queryService.findGraph(projectId);
        if (graph == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "项目图谱尚未创建");
        }
        ProjectGraphUpdateSuggestion suggestion = suggestionMapper.selectOne(
                new LambdaQueryWrapper<ProjectGraphUpdateSuggestion>()
                        .eq(ProjectGraphUpdateSuggestion::getGraphId, graph.getId())
                        .eq(ProjectGraphUpdateSuggestion::getStatus, "UPDATE_AVAILABLE")
                        .orderByDesc(ProjectGraphUpdateSuggestion::getId)
                        .last("LIMIT 1"));
        if (suggestion != null) {
            suggestion.setStatus("DISMISSED");
            suggestion.setUpdatedAt(LocalDateTime.now());
            suggestionMapper.updateById(suggestion);
        }
        ProjectGraph patch = new ProjectGraph();
        patch.setId(graph.getId());
        patch.setUpdateStatus("NO_UPDATE");
        patch.setUpdatedBy(userId);
        graphMapper.updateById(patch);
        return null;
    }

    private String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[\\s\\-_/\\\\（）()【】\\[\\]·.。,，:：;；\"'“”]+", "");
    }
}
