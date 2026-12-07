package com.researchos.literature;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.literature.analysis.LiteratureAnalysisService;
import com.researchos.literature.dto.CompareRequest;
import com.researchos.literature.dto.CompareResponse;
import com.researchos.literature.dto.SummaryResponse;
import com.researchos.task.TaskService;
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
 * 文献智能分析接口：发起摘要（异步）、查询摘要、多文献比较。
 */
@Tag(name = "文献分析")
@RestController
@RequestMapping("/api/v1")
public class PaperAnalysisController {

    private final LiteratureAnalysisService analysisService;
    private final TaskService taskService;

    public PaperAnalysisController(LiteratureAnalysisService analysisService, TaskService taskService) {
        this.analysisService = analysisService;
        this.taskService = taskService;
    }

    @Operation(summary = "发起结构化摘要（异步任务）")
    @WebLog
    @PostMapping("/papers/{id}/analysis")
    public Result<?> analyze(@AuthenticationPrincipal AuthPrincipal principal,
                             @PathVariable Long id) {
        return Result.success(taskService.toResponse(analysisService.requestSummary(id,
                principal.userId(), principal.roleCode())));
    }

    @Operation(summary = "查询最新结构化摘要")
    @WebLog
    @GetMapping("/papers/{id}/analysis")
    public Result<SummaryResponse> latest(@AuthenticationPrincipal AuthPrincipal principal,
                                          @PathVariable Long id) {
        return Result.success(analysisService.latest(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "多文献比较")
    @WebLog
    @PostMapping("/papers/compare")
    public Result<CompareResponse> compare(@AuthenticationPrincipal AuthPrincipal principal,
                                           @Valid @RequestBody CompareRequest request) {
        return Result.success(analysisService.compare(request.paperIds(), principal.userId(),
                principal.roleCode()));
    }
}
