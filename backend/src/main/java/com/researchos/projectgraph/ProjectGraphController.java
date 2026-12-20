package com.researchos.projectgraph;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.projectgraph.dto.ProjectGraphDtos;
import com.researchos.projectgraph.service.ProjectGraphBuildService;
import com.researchos.projectgraph.service.ProjectGraphQueryService;
import com.researchos.projectgraph.service.ProjectGraphReviewService;
import com.researchos.projectgraph.service.ProjectGraphUpdateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 项目级多论文知识图谱：按需构建、审核、发布、版本管理与更新提示。 */
@Tag(name = "项目知识图谱")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/project-graph")
public class ProjectGraphController {

    private final ProjectGraphQueryService queryService;
    private final ProjectGraphBuildService buildService;
    private final ProjectGraphReviewService reviewService;
    private final ProjectGraphUpdateService updateService;

    public ProjectGraphController(ProjectGraphQueryService queryService,
                                  ProjectGraphBuildService buildService,
                                  ProjectGraphReviewService reviewService,
                                  ProjectGraphUpdateService updateService) {
        this.queryService = queryService;
        this.buildService = buildService;
        this.reviewService = reviewService;
        this.updateService = updateService;
    }

    @Operation(summary = "项目图谱摘要（当前发布版本、草稿与更新状态）")
    @WebLog
    @GetMapping
    public Result<ProjectGraphDtos.SummaryResponse> summary(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId) {
        return Result.success(queryService.summary(projectId, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "可选论文列表（解析/知识提取/单篇正式图谱状态）")
    @WebLog
    @GetMapping("/papers")
    public Result<List<ProjectGraphDtos.PaperResponse>> papers(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId) {
        return Result.success(queryService.papers(projectId, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "发起项目图谱构建（V1.0 仅 FULL）")
    @WebLog
    @PostMapping("/builds")
    public Result<ProjectGraphDtos.BuildResponse> build(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @RequestBody ProjectGraphDtos.BuildRequest request) {
        return Result.success(buildService.requestBuild(projectId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "版本列表")
    @WebLog
    @GetMapping("/versions")
    public Result<PageResult<ProjectGraphDtos.VersionResponse>> versions(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(queryService.versions(projectId, principal.userId(), principal.roleCode(),
                pageNum, pageSize));
    }

    @Operation(summary = "版本对比")
    @WebLog
    @GetMapping("/versions/compare")
    public Result<ProjectGraphDtos.VersionCompareResponse> compare(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @RequestParam Long fromVersionId, @RequestParam Long toVersionId) {
        return Result.success(queryService.compare(projectId, fromVersionId, toVersionId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "版本详情")
    @WebLog
    @GetMapping("/versions/{versionId}")
    public Result<ProjectGraphDtos.VersionResponse> versionDetail(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @PathVariable Long versionId) {
        return Result.success(queryService.versionDetail(projectId, versionId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "版本图谱数据（节点/关系/证据/来源/合并候选）")
    @WebLog
    @GetMapping("/versions/{versionId}/graph")
    public Result<ProjectGraphDtos.VersionGraphResponse> graphData(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @PathVariable Long versionId) {
        return Result.success(queryService.graphData(projectId, versionId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "编辑/确认/拒绝草稿节点")
    @WebLog
    @PutMapping("/versions/{versionId}/nodes/{nodeId}")
    public Result<ProjectGraphDtos.NodeResponse> updateNode(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @PathVariable Long versionId, @PathVariable Long nodeId,
            @RequestBody ProjectGraphDtos.NodeUpdateRequest request) {
        return Result.success(reviewService.updateNode(projectId, versionId, nodeId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "编辑/确认/拒绝草稿关系")
    @WebLog
    @PutMapping("/versions/{versionId}/relations/{relationId}")
    public Result<ProjectGraphDtos.RelationResponse> updateRelation(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @PathVariable Long versionId, @PathVariable Long relationId,
            @RequestBody ProjectGraphDtos.RelationUpdateRequest request) {
        return Result.success(reviewService.updateRelation(projectId, versionId, relationId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "实体合并候选列表")
    @WebLog
    @GetMapping("/versions/{versionId}/merge-candidates")
    public Result<List<ProjectGraphDtos.MergeCandidateResponse>> mergeCandidates(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @PathVariable Long versionId) {
        return Result.success(reviewService.mergeCandidates(projectId, versionId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "接受实体合并")
    @WebLog
    @PostMapping("/versions/{versionId}/merge-candidates/{candidateId}/accept")
    public Result<ProjectGraphDtos.MergeCandidateResponse> acceptMerge(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @PathVariable Long versionId, @PathVariable Long candidateId) {
        return Result.success(reviewService.acceptMerge(projectId, versionId, candidateId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "拒绝实体合并")
    @WebLog
    @PostMapping("/versions/{versionId}/merge-candidates/{candidateId}/reject")
    public Result<ProjectGraphDtos.MergeCandidateResponse> rejectMerge(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @PathVariable Long versionId, @PathVariable Long candidateId) {
        return Result.success(reviewService.rejectMerge(projectId, versionId, candidateId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "发布草稿版本")
    @WebLog
    @PostMapping("/versions/{versionId}/publish")
    public Result<ProjectGraphDtos.VersionResponse> publish(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @PathVariable Long versionId) {
        return Result.success(reviewService.publish(projectId, versionId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "恢复历史版本为当前发布版本")
    @WebLog
    @PostMapping("/versions/{versionId}/restore")
    public Result<ProjectGraphDtos.VersionResponse> restore(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @PathVariable Long versionId) {
        return Result.success(reviewService.restore(projectId, versionId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "新增论文更新建议")
    @WebLog
    @GetMapping("/update-suggestion")
    public Result<ProjectGraphDtos.UpdateSuggestionResponse> updateSuggestion(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId) {
        return Result.success(queryService.updateSuggestion(projectId, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "暂不处理更新建议")
    @WebLog
    @PostMapping("/update-suggestion/dismiss")
    public Result<Void> dismissUpdateSuggestion(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId) {
        updateService.dismiss(projectId, principal.userId(), principal.roleCode());
        return Result.success(null);
    }
}
