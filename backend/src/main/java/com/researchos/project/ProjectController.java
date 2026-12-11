package com.researchos.project;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.project.dto.ProjectCreateRequest;
import com.researchos.project.dto.ProjectDefaultModelRequest;
import com.researchos.project.dto.ProjectOverviewResponse;
import com.researchos.project.dto.ProjectResponse;
import com.researchos.project.dto.ProjectUpdateRequest;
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

/**
 * 项目接口。所有操作都基于当前登录用户做归属校验。
 */
@Tag(name = "项目")
@RestController
@RequestMapping("/api/v1/projects")
public class ProjectController {

    private final ProjectService projectService;

    public ProjectController(ProjectService projectService) {
        this.projectService = projectService;
    }

    @Operation(summary = "分页查询项目")
    @WebLog
    @GetMapping
    public Result<PageResult<ProjectResponse>> list(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(projectService.list(principal.userId(), status, keyword, pageNum, pageSize));
    }

    @Operation(summary = "项目详情")
    @WebLog
    @GetMapping("/{id}")
    public Result<ProjectResponse> get(@AuthenticationPrincipal AuthPrincipal principal,
                                       @PathVariable Long id) {
        return Result.success(projectService.get(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "创建项目")
    @WebLog
    @PostMapping
    public Result<ProjectResponse> create(@AuthenticationPrincipal AuthPrincipal principal,
                                          @Valid @RequestBody ProjectCreateRequest request) {
        return Result.success(projectService.create(principal.userId(), request));
    }

    @Operation(summary = "更新项目（含归档）")
    @WebLog
    @PutMapping("/{id}")
    public Result<ProjectResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
                                          @PathVariable Long id,
                                          @Valid @RequestBody ProjectUpdateRequest request) {
        return Result.success(projectService.update(id, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "设置/清除项目默认模型")
    @WebLog
    @PutMapping("/{id}/default-model")
    public Result<ProjectResponse> updateDefaultModel(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @PathVariable Long id,
                                                      @RequestBody ProjectDefaultModelRequest request) {
        return Result.success(projectService.updateDefaultModel(id, principal.userId(),
                principal.roleCode(), request.modelProfileId()));
    }

    @Operation(summary = "删除项目（级联软删除）")
    @WebLog
    @DeleteMapping("/{id}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal,
                               @PathVariable Long id) {
        projectService.delete(id, principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "项目概览统计")
    @WebLog
    @GetMapping("/{id}/overview")
    public Result<ProjectOverviewResponse> overview(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long id) {
        return Result.success(projectService.overview(id, principal.userId(), principal.roleCode()));
    }
}
