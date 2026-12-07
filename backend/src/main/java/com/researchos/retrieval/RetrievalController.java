package com.researchos.retrieval;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.retrieval.dto.EmbedRequest;
import com.researchos.retrieval.dto.RetrievalPreviewResponse;
import com.researchos.retrieval.mapper.RetrievalMapper;
import com.researchos.task.TaskService;
import com.researchos.task.dto.TaskResponse;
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

/**
 * 检索接口：供调试面板与后续 Agent 复用。
 */
@Tag(name = "检索")
@RestController
@RequestMapping("/api/v1")
public class RetrievalController {

    private final RetrievalService retrievalService;
    private final TaskService taskService;
    private final ProjectAccessGuard accessGuard;
    private final RetrievalMapper retrievalMapper;

    public RetrievalController(RetrievalService retrievalService, TaskService taskService,
                               ProjectAccessGuard accessGuard, RetrievalMapper retrievalMapper) {
        this.retrievalService = retrievalService;
        this.taskService = taskService;
        this.accessGuard = accessGuard;
        this.retrievalMapper = retrievalMapper;
    }

    @Operation(summary = "检索预览（调试）")
    @WebLog
    @GetMapping("/projects/{projectId}/retrieval/preview")
    public Result<RetrievalPreviewResponse> preview(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long projectId,
                                                    @RequestParam String query,
                                                    @RequestParam(defaultValue = "8") int topK) {
        return Result.success(retrievalService.preview(projectId, principal.userId(),
                principal.roleCode(), query, topK));
    }

    @Operation(summary = "生成或重建向量（异步任务）")
    @WebLog
    @PostMapping("/projects/{projectId}/retrieval/embed")
    public Result<TaskResponse> embed(@AuthenticationPrincipal AuthPrincipal principal,
                                      @PathVariable Long projectId,
                                      @RequestBody(required = false) EmbedRequest request) {
        accessGuard.require(projectId, principal.userId(), principal.roleCode());
        Long paperId = request == null ? null : request.paperId();
        if (paperId != null && retrievalMapper.countProjectPaper(projectId, paperId) == 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "文献不属于当前项目");
        }
        return Result.success(taskService.toResponse(
                taskService.createEmbeddingTask(principal.userId(), projectId, paperId)));
    }
}
