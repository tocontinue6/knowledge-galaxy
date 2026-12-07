package com.researchos.graph;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.graph.dto.GraphImportRequest;
import com.researchos.graph.dto.GraphImportResponse;
import com.researchos.graph.dto.GraphVersionCompareResponse;
import com.researchos.graph.dto.GraphVersionCreateRequest;
import com.researchos.graph.dto.GraphVersionDetailResponse;
import com.researchos.graph.dto.GraphVersionResponse;
import com.researchos.graph.dto.KnowledgeGraphResponse;
import com.researchos.graph.dto.KnowledgeRelationCreateRequest;
import com.researchos.graph.dto.KnowledgeRelationResponse;
import com.researchos.graph.dto.KnowledgeRelationUpdateRequest;
import com.researchos.graph.dto.RelationSuggestResponse;
import com.researchos.knowledge.dto.ReviewRequest;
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

    public KnowledgeGraphController(KnowledgeGraphService graphService,
                                    KnowledgeGraphVersionService versionService) {
        this.graphService = graphService;
        this.versionService = versionService;
    }

    @Operation(summary = "项目知识图谱（节点 + 边 + 统计）")
    @WebLog
    @GetMapping("/projects/{projectId}/knowledge/graph")
    public Result<KnowledgeGraphResponse> graph(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam(defaultValue = "false") boolean includePendingRelations) {
        return Result.success(graphService.graph(projectId, principal.userId(), principal.roleCode(),
                includePendingRelations));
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
