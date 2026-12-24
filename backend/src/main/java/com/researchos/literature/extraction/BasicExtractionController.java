package com.researchos.literature.extraction;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.literature.extraction.dto.BasicExtractionResponse;
import com.researchos.task.TaskService;
import com.researchos.task.dto.TaskResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 关联论文基础研究信息提取接口（第 2 步）：查询最新提取结果（含证据、页码、状态）与手动重新发起。
 */
@Tag(name = "基础研究信息提取")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/papers/{paperId}/basic-extraction")
public class BasicExtractionController {

    private final BasicExtractionService basicExtractionService;
    private final TaskService taskService;

    public BasicExtractionController(BasicExtractionService basicExtractionService, TaskService taskService) {
        this.basicExtractionService = basicExtractionService;
        this.taskService = taskService;
    }

    @Operation(summary = "查询论文最新基础研究信息提取结果（字段、原文证据、页码与状态）")
    @WebLog
    @GetMapping
    public Result<BasicExtractionResponse> latest(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long projectId,
                                                  @PathVariable Long paperId) {
        return Result.success(basicExtractionService.latest(projectId, paperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "手动发起或重新发起论文基础研究信息提取（异步任务）")
    @WebLog
    @PostMapping
    public Result<TaskResponse> trigger(@AuthenticationPrincipal AuthPrincipal principal,
                                        @PathVariable Long projectId,
                                        @PathVariable Long paperId) {
        return Result.success(taskService.toResponse(basicExtractionService.requestExtraction(
                projectId, paperId, principal.userId(), principal.roleCode())));
    }
}
