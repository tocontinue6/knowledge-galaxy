package com.researchos.papergraph.mainline;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.papergraph.mainline.dto.PaperMainlineDetailResponse;
import com.researchos.papergraph.mainline.dto.PaperMainlineEdgeRequest;
import com.researchos.papergraph.mainline.dto.PaperMainlineNodeRequest;
import com.researchos.papergraph.mainline.dto.PaperMainlineVersionItem;
import com.researchos.task.TaskService;
import com.researchos.task.dto.TaskResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 单篇论文研究主线流程图接口：按需生成、详情与版本、节点与流程连接编辑。
 */
@Tag(name = "单篇论文研究主线流程图")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/paper-mainline")
public class PaperMainlineController {

    private final PaperMainlineService mainlineService;
    private final TaskService taskService;

    public PaperMainlineController(PaperMainlineService mainlineService, TaskService taskService) {
        this.mainlineService = mainlineService;
        this.taskService = taskService;
    }

    @Operation(summary = "当前论文研究主线详情（尚未生成返回 null）")
    @WebLog
    @GetMapping("/papers/{paperId}")
    public Result<PaperMainlineDetailResponse> detail(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId) {
        return Result.success(mainlineService.detail(projectId, paperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "用户主动发起研究主线生成任务（需已有正式图谱）")
    @WebLog
    @PostMapping("/papers/{paperId}/generate")
    public Result<TaskResponse> generate(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId) {
        return Result.success(taskService.toResponse(mainlineService.requestGeneration(
                projectId, paperId, principal.userId(), principal.roleCode())));
    }

    @Operation(summary = "研究主线版本列表（含历史版本）")
    @WebLog
    @GetMapping("/papers/{paperId}/versions")
    public Result<List<PaperMainlineVersionItem>> versions(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId) {
        return Result.success(mainlineService.versions(projectId, paperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "恢复旧版本（切换当前生效版本，不覆盖历史）")
    @WebLog
    @PostMapping("/papers/{paperId}/versions/{versionId}/restore")
    public Result<PaperMainlineDetailResponse> restoreVersion(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId, @PathVariable Long versionId) {
        return Result.success(mainlineService.restoreVersion(projectId, paperId, versionId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "新增研究主线节点")
    @WebLog
    @PostMapping("/mainlines/{mainlineId}/nodes")
    public Result<PaperMainlineDetailResponse> createNode(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long mainlineId,
            @RequestBody PaperMainlineNodeRequest request) {
        return Result.success(mainlineService.createNode(projectId, mainlineId, request,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "编辑研究主线节点（字段为空保持原值）")
    @WebLog
    @PutMapping("/mainlines/{mainlineId}/nodes/{nodeId}")
    public Result<PaperMainlineDetailResponse> updateNode(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long mainlineId, @PathVariable Long nodeId,
            @RequestBody PaperMainlineNodeRequest request) {
        return Result.success(mainlineService.updateNode(projectId, mainlineId, nodeId, request,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "删除研究主线节点及其连接与证据")
    @WebLog
    @DeleteMapping("/mainlines/{mainlineId}/nodes/{nodeId}")
    public Result<PaperMainlineDetailResponse> deleteNode(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long mainlineId, @PathVariable Long nodeId) {
        return Result.success(mainlineService.deleteNode(projectId, mainlineId, nodeId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "新增研究主线流程连接")
    @WebLog
    @PostMapping("/mainlines/{mainlineId}/edges")
    public Result<PaperMainlineDetailResponse> createEdge(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long mainlineId,
            @RequestBody PaperMainlineEdgeRequest request) {
        return Result.success(mainlineService.createEdge(projectId, mainlineId, request,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "编辑研究主线流程连接（字段为空保持原值）")
    @WebLog
    @PutMapping("/mainlines/{mainlineId}/edges/{edgeId}")
    public Result<PaperMainlineDetailResponse> updateEdge(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long mainlineId, @PathVariable Long edgeId,
            @RequestBody PaperMainlineEdgeRequest request) {
        return Result.success(mainlineService.updateEdge(projectId, mainlineId, edgeId, request,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "删除研究主线流程连接")
    @WebLog
    @DeleteMapping("/mainlines/{mainlineId}/edges/{edgeId}")
    public Result<PaperMainlineDetailResponse> deleteEdge(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long mainlineId, @PathVariable Long edgeId) {
        return Result.success(mainlineService.deleteEdge(projectId, mainlineId, edgeId,
                principal.userId(), principal.roleCode()));
    }
}
