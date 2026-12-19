package com.researchos.graph;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.graph.dto.GraphDraftRequest;
import com.researchos.graph.dto.GraphImportRequest;
import com.researchos.graph.dto.GraphImportResponse;
import com.researchos.graph.dto.GraphPathExploreResponse;
import com.researchos.graph.dto.GraphQuery;
import com.researchos.graph.dto.CrossPaperExploreResponse;
import com.researchos.graph.dto.GraphVersionCompareResponse;
import com.researchos.graph.dto.GraphVersionCreateRequest;
import com.researchos.graph.dto.GraphVersionDetailResponse;
import com.researchos.graph.dto.GraphVersionResponse;
import com.researchos.graph.dto.KnowledgeGraphResponse;
import com.researchos.graph.dto.KnowledgeRelationCreateRequest;
import com.researchos.graph.dto.KnowledgeRelationDetailResponse;
import com.researchos.graph.dto.KnowledgeRelationResponse;
import com.researchos.graph.dto.KnowledgeRelationUpdateRequest;
import com.researchos.graph.dto.RelationSuggestResponse;
import com.researchos.graph.router.GraphQueryRouter;
import com.researchos.knowledge.dto.BatchReviewRequest;
import com.researchos.knowledge.dto.BatchReviewResponse;
import com.researchos.knowledge.dto.ReviewRequest;
import com.researchos.task.TaskService;
import com.researchos.task.dto.TaskResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识图谱接口：图数据、关系 CRUD、AI 关系推荐与审核。
 */
@Tag(name = "知识图谱")
@RestController
@RequestMapping("/api/v1")
public class KnowledgeGraphController {

    private final KnowledgeGraphService graphService;
    private final KnowledgeGraphVersionService versionService;
    private final KnowledgeGraphDraftService draftService;
    private final GraphQueryRouter graphQueryRouter;
    private final TaskService taskService;

    public KnowledgeGraphController(KnowledgeGraphService graphService,
                                    KnowledgeGraphVersionService versionService,
                                    KnowledgeGraphDraftService draftService,
                                    GraphQueryRouter graphQueryRouter,
                                    TaskService taskService) {
        this.graphService = graphService;
        this.versionService = versionService;
        this.draftService = draftService;
        this.graphQueryRouter = graphQueryRouter;
        this.taskService = taskService;
    }

    @Operation(summary = "生成知识图谱草稿（AI 抽取 → 去重 → 候选关系，异步任务）")
    @WebLog
    @PostMapping("/projects/{projectId}/knowledge/graph/draft")
    public Result<TaskResponse> createDraft(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @Valid @RequestBody GraphDraftRequest request) {
        return Result.success(taskService.toResponse(draftService.requestDraft(projectId,
                request.paperId(), principal.userId(), principal.roleCode())));
    }

    @Operation(summary = "项目知识图谱（按视图查询节点、边与统计）")
    @WebLog
    @GetMapping("/projects/{projectId}/knowledge/graph")
    public Result<KnowledgeGraphResponse> graph(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam(required = false) String view,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long paperId,
            @RequestParam(required = false) String knowledgeType,
            @RequestParam(required = false) String relationType,
            @RequestParam(required = false) String reviewStatus,
            @RequestParam(required = false) Long nodeId,
            @RequestParam(required = false) Integer depth,
            @RequestParam(required = false) Integer limit,
            @RequestParam(defaultValue = "false") boolean includePendingRelations) {
        GraphQuery query = new GraphQuery(view, keyword, paperId, knowledgeType, relationType,
                reviewStatus, nodeId, depth, limit, includePendingRelations);
        return Result.success(graphQueryRouter.loadView(projectId, principal.userId(),
                principal.roleCode(), query));
    }

    @Operation(summary = "关系路径探索（只遍历已审核关系，限制深度与路径数）")
    @WebLog
    @GetMapping("/projects/{projectId}/knowledge/graph/paths")
    public Result<GraphPathExploreResponse> paths(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam Long sourceId,
            @RequestParam Long targetId,
            @RequestParam(required = false) Integer maxDepth,
            @RequestParam(required = false) Integer maxPaths) {
        return Result.success(graphQueryRouter.paths(projectId, principal.userId(),
                principal.roleCode(), sourceId, targetId, maxDepth, maxPaths));
    }

    @Operation(summary = "跨论文探索（按明确关系与来源证据分组，不做语义相似推断）")
    @WebLog
    @GetMapping("/projects/{projectId}/knowledge/cross-paper")
    public Result<CrossPaperExploreResponse> crossPaper(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam Long knowledgeId) {
        return Result.success(graphQueryRouter.crossPaper(projectId, principal.userId(),
                principal.roleCode(), knowledgeId));
    }

    @Operation(summary = "创建知识图谱版本快照")
    @WebLog
    @PostMapping("/projects/{projectId}/knowledge/graph/versions")
    public Result<GraphVersionResponse> createVersion(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @RequestBody(required = false) GraphVersionCreateRequest request) {
        String note = request == null ? null : request.changeNote();
        return Result.success(versionService.create(projectId, principal.userId(),
                principal.roleCode(), note));
    }

    @Operation(summary = "知识图谱版本列表")
    @WebLog
    @GetMapping("/projects/{projectId}/knowledge/graph/versions")
    public Result<List<GraphVersionResponse>> versions(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId) {
        return Result.success(versionService.list(projectId, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "当前已发布版本（未发布时返回 null）")
    @WebLog
    @GetMapping("/projects/{projectId}/knowledge/graph/versions/published")
    public Result<GraphVersionResponse> publishedVersion(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId) {
        return Result.success(versionService.published(projectId, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "创建并发布当前图谱基线快照")
    @WebLog
    @PostMapping("/projects/{projectId}/knowledge/graph/versions/publish")
    public Result<GraphVersionResponse> publishCurrent(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @RequestBody(required = false) GraphVersionCreateRequest request) {
        String note = request == null ? null : request.changeNote();
        return Result.success(versionService.createAndPublish(projectId, principal.userId(),
                principal.roleCode(), note));
    }

    @Operation(summary = "发布指定图谱版本（同项目仅保留一个已发布版本）")
    @WebLog
    @PostMapping("/projects/{projectId}/knowledge/graph/versions/{versionId}/publish")
    public Result<GraphVersionResponse> publishVersion(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @PathVariable Long versionId) {
        return Result.success(versionService.publish(projectId, versionId, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "知识图谱版本详情")
    @WebLog
    @GetMapping("/projects/{projectId}/knowledge/graph/versions/{versionId}")
    public Result<GraphVersionDetailResponse> versionDetail(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @PathVariable Long versionId) {
        return Result.success(versionService.detail(projectId, versionId, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "对比两个知识图谱版本")
    @WebLog
    @GetMapping("/projects/{projectId}/knowledge/graph/versions/compare")
    public Result<GraphVersionCompareResponse> compareVersions(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @RequestParam Long fromId, @RequestParam Long toId) {
        return Result.success(versionService.compare(projectId, fromId, toId, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "恢复到指定知识图谱版本（恢复前自动备份）")
    @WebLog
    @PostMapping("/projects/{projectId}/knowledge/graph/versions/{versionId}/restore")
    public Result<GraphVersionResponse> restoreVersion(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @PathVariable Long versionId) {
        return Result.success(versionService.restore(projectId, versionId, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "项目知识关系列表，可按审核状态过滤")
    @WebLog
    @GetMapping("/projects/{projectId}/knowledge/relations")
    public Result<List<KnowledgeRelationResponse>> listRelations(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam(required = false) String reviewStatus) {
        return Result.success(graphService.listRelations(projectId, principal.userId(),
                principal.roleCode(), reviewStatus));
    }

    @Operation(summary = "手工创建知识关系（直接生效）")
    @WebLog
    @PostMapping("/projects/{projectId}/knowledge/relations")
    public Result<KnowledgeRelationResponse> create(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @Valid @RequestBody KnowledgeRelationCreateRequest request) {
        return Result.success(graphService.create(projectId, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "AI 推荐知识关系（候选关系默认待审核）")
    @WebLog
    @PostMapping("/projects/{projectId}/knowledge/relations/suggest")
    public Result<RelationSuggestResponse> suggest(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId) {
        return Result.success(graphService.suggest(projectId, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "导入知识图谱（JSON 节点与关系）")
    @WebLog
    @PostMapping("/projects/{projectId}/knowledge/graph/import")
    public Result<GraphImportResponse> importGraph(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @Valid @RequestBody GraphImportRequest request) {
        return Result.success(graphService.importGraph(projectId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "单条知识的直接关联关系")
    @WebLog
    @GetMapping("/knowledge/{id}/relations")
    public Result<List<KnowledgeRelationResponse>> related(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id) {
        return Result.success(graphService.related(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "指定实体出现的图谱视图（跨图谱跳转使用同一实体 ID）")
    @WebLog
    @GetMapping("/knowledge/{id}/graph-views")
    public Result<List<String>> graphViews(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id) {
        return Result.success(graphService.graphViews(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "知识关系详情（含来源论文与多条原文证据）")
    @WebLog
    @GetMapping("/knowledge/relations/{relationId}")
    public Result<KnowledgeRelationDetailResponse> relationDetail(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long relationId) {
        return Result.success(graphService.relationDetail(relationId, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "编辑知识关系")
    @WebLog
    @PutMapping("/knowledge/relations/{relationId}")
    public Result<KnowledgeRelationResponse> update(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long relationId,
            @Valid @RequestBody KnowledgeRelationUpdateRequest request) {
        return Result.success(graphService.update(relationId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "删除知识关系")
    @WebLog
    @DeleteMapping("/knowledge/relations/{relationId}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal,
                               @PathVariable Long relationId) {
        graphService.delete(relationId, principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "批量审核候选关系（仅处理待审核关系）")
    @WebLog
    @PostMapping("/projects/{projectId}/knowledge/relations/batch-review")
    public Result<BatchReviewResponse> batchReviewRelations(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @Valid @RequestBody BatchReviewRequest request) {
        return Result.success(graphService.batchReviewRelations(projectId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "确认候选知识关系")
    @WebLog
    @PostMapping("/knowledge/relations/{relationId}/approve")
    public Result<KnowledgeRelationResponse> approve(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long relationId,
            @RequestBody(required = false) ReviewRequest request) {
        String note = request == null ? null : request.note();
        return Result.success(graphService.approve(relationId, principal.userId(), principal.roleCode(), note));
    }

    @Operation(summary = "驳回候选知识关系（必须填原因）")
    @WebLog
    @PostMapping("/knowledge/relations/{relationId}/reject")
    public Result<KnowledgeRelationResponse> reject(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long relationId,
            @RequestBody(required = false) ReviewRequest request) {
        String note = request == null ? null : request.note();
        return Result.success(graphService.reject(relationId, principal.userId(), principal.roleCode(), note));
    }
}
