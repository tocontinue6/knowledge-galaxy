package com.researchos.projectgraph.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.util.JsonUtils;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.papergraph.PaperGraphFormal;
import com.researchos.papergraph.mapper.PaperGraphFormalMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.projectgraph.dto.KnowledgeBaseOverviewResponse;
import com.researchos.projectgraph.mapper.ProjectGraphMapper;
import com.researchos.projectgraph.mapper.ProjectGraphUpdateSuggestionMapper;
import com.researchos.projectgraph.mapper.ProjectGraphVersionMapper;
import com.researchos.projectgraph.model.ProjectGraph;
import com.researchos.projectgraph.model.ProjectGraphUpdateSuggestion;
import com.researchos.projectgraph.model.ProjectGraphVersion;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/** 项目级知识库积累统计（复用现有论文、知识点与单篇正式图谱数据）。 */
@Service
public class KnowledgeBaseOverviewService {

    private final ProjectAccessGuard accessGuard;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperMapper paperMapper;
    private final KnowledgeItemMapper knowledgeItemMapper;
    private final PaperGraphFormalMapper formalMapper;
    private final ProjectGraphMapper graphMapper;
    private final ProjectGraphVersionMapper versionMapper;
    private final ProjectGraphUpdateSuggestionMapper suggestionMapper;

    public KnowledgeBaseOverviewService(ProjectAccessGuard accessGuard,
                                        ProjectPaperMapper projectPaperMapper,
                                        PaperMapper paperMapper,
                                        KnowledgeItemMapper knowledgeItemMapper,
                                        PaperGraphFormalMapper formalMapper,
                                        ProjectGraphMapper graphMapper,
                                        ProjectGraphVersionMapper versionMapper,
                                        ProjectGraphUpdateSuggestionMapper suggestionMapper) {
        this.accessGuard = accessGuard;
        this.projectPaperMapper = projectPaperMapper;
        this.paperMapper = paperMapper;
        this.knowledgeItemMapper = knowledgeItemMapper;
        this.formalMapper = formalMapper;
        this.graphMapper = graphMapper;
        this.versionMapper = versionMapper;
        this.suggestionMapper = suggestionMapper;
    }

    public KnowledgeBaseOverviewResponse overview(Long projectId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        List<ProjectPaper> links = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getDeleted, 0L));
        List<Long> paperIds = new ArrayList<>();
        for (ProjectPaper link : links) {
            if (link.getPaperId() != null) {
                paperIds.add(link.getPaperId());
            }
        }
        int parsedCount = 0;
        int extractedCount = 0;
        int extractingCount = 0;
        List<Paper> papers = paperIds.isEmpty() ? List.of() : paperMapper.selectBatchIds(paperIds);
        for (Paper paper : papers) {
            if (paper.getDeleted() != null && paper.getDeleted() != 0L) {
                continue;
            }
            boolean parsed = "COMPLETED".equals(paper.getParseStatus());
            if (parsed) {
                parsedCount++;
            }
            if ("SUCCEEDED".equals(paper.getKnowledgeStatus())) {
                extractedCount++;
            }
            boolean parseRunning = "PENDING".equals(paper.getParseStatus())
                    || "PROCESSING".equals(paper.getParseStatus());
            if (parseRunning || "PROCESSING".equals(paper.getKnowledgeStatus())) {
                extractingCount++;
            }
        }
        int knowledgeCount = countKnowledge(projectId, null);
        int approvedCount = countKnowledge(projectId, "APPROVED");
        int pendingCount = countKnowledge(projectId, "PENDING");
        LambdaQueryWrapper<PaperGraphFormal> formalWrapper = new LambdaQueryWrapper<PaperGraphFormal>()
                .eq(PaperGraphFormal::getProjectId, projectId)
                .eq(PaperGraphFormal::getStatus, "ACTIVE")
                .eq(PaperGraphFormal::getDeleted, 0L);
        if (!paperIds.isEmpty()) {
            formalWrapper.in(PaperGraphFormal::getPaperId, paperIds);
        }
        int formalCount = Math.toIntExact(formalMapper.selectCount(formalWrapper));

        String knowledgeStatus = deriveStatus(papers.size(), parsedCount, extractedCount,
                extractingCount, knowledgeCount);
        return new KnowledgeBaseOverviewResponse(papers.size(), parsedCount, extractedCount,
                extractingCount, knowledgeCount, approvedCount, pendingCount, formalCount,
                knowledgeStatus, graphSummary(projectId));
    }

    private int countKnowledge(Long projectId, String reviewStatus) {
        LambdaQueryWrapper<KnowledgeItem> wrapper = new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId)
                .eq(KnowledgeItem::getDeleted, 0L);
        if (reviewStatus != null) {
            wrapper.eq(KnowledgeItem::getReviewStatus, reviewStatus);
        }
        return Math.toIntExact(knowledgeItemMapper.selectCount(wrapper));
    }

    private String deriveStatus(int paperTotal, int parsedCount, int extractedCount,
                                int extractingCount, int knowledgeCount) {
        if (extractingCount > 0) {
            return "PROCESSING";
        }
        if (paperTotal == 0 || (parsedCount == 0 && knowledgeCount == 0)) {
            return "EMPTY";
        }
        if (extractedCount == 0 || knowledgeCount == 0) {
            return "COLLECTING";
        }
        return "READY";
    }

    private KnowledgeBaseOverviewResponse.GraphSummary graphSummary(Long projectId) {
        ProjectGraph graph = graphMapper.selectOne(new LambdaQueryWrapper<ProjectGraph>()
                .eq(ProjectGraph::getProjectId, projectId)
                .eq(ProjectGraph::getDeleted, 0L)
                .orderByDesc(ProjectGraph::getId)
                .last("LIMIT 1"));
        if (graph == null) {
            return null;
        }
        ProjectGraphVersion published = graph.getCurrentPublishedVersionId() == null ? null
                : versionMapper.selectById(graph.getCurrentPublishedVersionId());
        ProjectGraphVersion draft = graph.getLatestDraftVersionId() == null ? null
                : versionMapper.selectById(graph.getLatestDraftVersionId());
        ProjectGraphUpdateSuggestion suggestion = suggestionMapper.selectOne(
                new LambdaQueryWrapper<ProjectGraphUpdateSuggestion>()
                        .eq(ProjectGraphUpdateSuggestion::getGraphId, graph.getId())
                        .eq(ProjectGraphUpdateSuggestion::getStatus, "UPDATE_AVAILABLE")
                        .orderByDesc(ProjectGraphUpdateSuggestion::getId)
                        .last("LIMIT 1"));
        int newPaperCount = 0;
        if (suggestion != null && suggestion.getNewPaperIds() != null) {
            List<?> ids = JsonUtils.fromJson(suggestion.getNewPaperIds(), List.class);
            newPaperCount = ids == null ? 0 : ids.size();
        }
        return new KnowledgeBaseOverviewResponse.GraphSummary(graph.getId(), graph.getName(),
                graph.getStatus(),
                graph.getCurrentPublishedVersionId(),
                published == null ? null : published.getVersionNo(),
                published == null ? null : published.getPublishedAt(),
                graph.getLatestDraftVersionId(),
                draft == null ? null : draft.getVersionNo(),
                graph.getUpdateStatus(), newPaperCount);
    }
}
