package com.researchos.researchrelation;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.researchrelation.dto.MainlineRelatedNodeResponse;
import com.researchos.researchrelation.dto.ResearchRelationAnalysisResponse;
import com.researchos.researchrelation.dto.ResearchRelationAnalyzeRequest;
import com.researchos.researchrelation.dto.ResearchRelationConfirmRequest;
import com.researchos.researchrelation.dto.ResearchRelationJointReadingResponse;
import com.researchos.task.TaskRecord;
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

import java.util.List;

/**
 * 核心论文与已纳入关联论文的重要研究关系接口（第 3 步）：
 * 查询已保存结果（含过期状态）、手动发起/重新分析、用户确认或驳回关系。
 */
@Tag(name = "研究关系分析")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/research-relations")
public class ResearchRelationController {

    private final ResearchRelationService researchRelationService;
    private final TaskService taskService;

    public ResearchRelationController(ResearchRelationService researchRelationService, TaskService taskService) {
        this.researchRelationService = researchRelationService;
        this.taskService = taskService;
    }

    @Operation(summary = "查询核心论文与各已纳入关联论文的最新研究关系分析（不调用 AI）")
    @WebLog
    @GetMapping
    public Result<List<ResearchRelationAnalysisResponse>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                                               @PathVariable Long projectId,
                                                               @RequestParam Long corePaperId) {
        return Result.success(researchRelationService.listForCore(projectId, corePaperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "查询核心论文与指定关联论文的最新研究关系分析（不调用 AI）")
    @WebLog
    @GetMapping("/pair")
    public Result<ResearchRelationAnalysisResponse> pair(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @PathVariable Long projectId,
                                                         @RequestParam Long corePaperId,
                                                         @RequestParam Long relatedPaperId) {
        return Result.success(researchRelationService.getPair(projectId, corePaperId, relatedPaperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "研究主线方法节点关联入口：按方法节点聚合有效关联论文（不调用 AI）")
    @WebLog
    @GetMapping("/by-mainline-node")
    public Result<List<MainlineRelatedNodeResponse>> byMainlineNode(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam Long corePaperId) {
        return Result.success(researchRelationService.listByMainlineNode(projectId, corePaperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "基于已保存研究关系的联合阅读数据（不调用 AI）")
    @WebLog
    @GetMapping("/joint-reading")
    public Result<ResearchRelationJointReadingResponse> jointReading(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam Long corePaperId,
            @RequestParam(required = false) List<Long> relatedPaperIds,
            @RequestParam(required = false) Long mainlineNodeId) {
        return Result.success(researchRelationService.jointReading(projectId, corePaperId,
                relatedPaperIds, mainlineNodeId, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "手动发起或重新分析重要研究关系（异步任务）")
    @WebLog
    @PostMapping("/analyze")
    public Result<List<TaskResponse>> analyze(@AuthenticationPrincipal AuthPrincipal principal,
                                              @PathVariable Long projectId,
                                              @RequestBody ResearchRelationAnalyzeRequest request) {
        List<TaskRecord> tasks = researchRelationService.requestAnalysis(projectId, request,
                principal.userId(), principal.roleCode());
        return Result.success(tasks.stream().map(taskService::toResponse).toList());
    }

    @Operation(summary = "确认或驳回一条研究关系")
    @WebLog
    @PostMapping("/relations/{relationId}/confirm")
    public Result<ResearchRelationAnalysisResponse> confirm(@AuthenticationPrincipal AuthPrincipal principal,
                                                            @PathVariable Long projectId,
                                                            @PathVariable Long relationId,
                                                            @RequestBody ResearchRelationConfirmRequest request) {
        return Result.success(researchRelationService.confirm(projectId, relationId, request,
                principal.userId(), principal.roleCode()));
    }
}
