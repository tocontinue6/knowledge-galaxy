package com.researchos.graph.projection;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import com.researchos.graph.projection.dto.EmergencyFallbackRequest;
import com.researchos.graph.projection.dto.GraphOutboxEventResponse;
import com.researchos.graph.projection.dto.GraphProjectionResponse;
import com.researchos.graph.projection.dto.GraphReconcileResponse;
import com.researchos.graph.projection.dto.GraphRouteLogResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 图谱投影管理接口（仅 ADMIN）：项目投影状态、重建、对账、失败事件重放、路由日志与紧急回退开关。
 */
@Tag(name = "图谱投影管理")
@RestController
@RequestMapping("/api/v1/admin/graph-projection")
public class GraphProjectionController {

    private final GraphProjectionService projectionService;

    public GraphProjectionController(GraphProjectionService projectionService) {
        this.projectionService = projectionService;
    }

    @Operation(summary = "项目投影状态列表（ADMIN）")
    @WebLog
    @GetMapping("/projects")
    public Result<PageResult<GraphProjectionResponse>> projects(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize) {
        requireAdmin(principal);
        return Result.success(projectionService.listProjects(status, pageNum, pageSize));
    }

    @Operation(summary = "单项目投影详情（ADMIN）")
    @WebLog
    @GetMapping("/projects/{projectId}")
    public Result<GraphProjectionResponse> project(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @PathVariable Long projectId) {
        requireAdmin(principal);
        return Result.success(projectionService.getProject(projectId));
    }

    @Operation(summary = "项目级重建（清空项目子图后全量回填，ADMIN）")
    @WebLog
    @PostMapping("/projects/{projectId}/rebuild")
    public Result<GraphProjectionResponse> rebuild(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @PathVariable Long projectId) {
        requireAdmin(principal);
        return Result.success(projectionService.requestBackfill(projectId, principal.userId(), true));
    }

    @Operation(summary = "项目级对账（差异回 MySQL 重投影，ADMIN）")
    @WebLog
    @PostMapping("/projects/{projectId}/reconcile")
    public Result<GraphReconcileResponse> reconcile(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long projectId) {
        requireAdmin(principal);
        return Result.success(projectionService.reconcile(projectId, principal.userId()));
    }

    @Operation(summary = "失败/死信投影事件列表（ADMIN）")
    @WebLog
    @GetMapping("/events")
    public Result<PageResult<GraphOutboxEventResponse>> events(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long projectId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize) {
        requireAdmin(principal);
        return Result.success(projectionService.listEvents(status, projectId, pageNum, pageSize));
    }

    @Operation(summary = "重放单条失败/死信事件（按批次整体重放，ADMIN）")
    @WebLog
    @PostMapping("/events/{id}/replay")
    public Result<GraphOutboxEventResponse> replay(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @PathVariable Long id) {
        requireAdmin(principal);
        return Result.success(projectionService.replayEvent(id, principal.userId()));
    }

    @Operation(summary = "图查询路由与回退日志（ADMIN）")
    @WebLog
    @GetMapping("/route-logs")
    public Result<PageResult<GraphRouteLogResponse>> routeLogs(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) Long projectId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        requireAdmin(principal);
        return Result.success(projectionService.listRouteLogs(projectId, pageNum, pageSize));
    }

    @Operation(summary = "全局紧急回退开关（ADMIN，开启后所有项目强制 MySQL）")
    @WebLog
    @PostMapping("/emergency-fallback")
    public Result<Map<String, Object>> emergencyFallback(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestBody(required = false) EmergencyFallbackRequest request) {
        requireAdmin(principal);
        return Result.success(projectionService.updateEmergencyFallback(principal.userId(),
                request == null ? null : request.enabled()));
    }

    private void requireAdmin(AuthPrincipal principal) {
        if (principal == null || !"ADMIN".equals(principal.roleCode())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅管理员可操作图谱投影管理接口");
        }
    }
}
