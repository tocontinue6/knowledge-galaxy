package com.researchos.literature;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.literature.dto.ProjectCorePaperRequest;
import com.researchos.literature.dto.ProjectCorePaperResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 项目研究任务核心论文角色接口：读取当前核心论文、将任意项目论文设为新核心论文。
 */
@Tag(name = "项目核心论文")
@RestController
@RequestMapping("/api/v1")
public class ProjectCorePaperController {

    private final ProjectCorePaperService projectCorePaperService;

    public ProjectCorePaperController(ProjectCorePaperService projectCorePaperService) {
        this.projectCorePaperService = projectCorePaperService;
    }

    @Operation(summary = "获取当前研究任务核心论文")
    @WebLog
    @GetMapping("/projects/{projectId}/core-paper")
    public Result<ProjectCorePaperResponse> current(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long projectId) {
        return Result.success(projectCorePaperService.current(projectId, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "将项目内任意论文设为当前研究任务核心论文")
    @WebLog
    @PostMapping("/projects/{projectId}/core-paper")
    public Result<ProjectCorePaperResponse> setCurrent(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long projectId,
                                                       @Valid @RequestBody ProjectCorePaperRequest request) {
        return Result.success(projectCorePaperService.setCurrent(projectId, request.paperId(),
                principal.userId(), principal.roleCode()));
    }
}
