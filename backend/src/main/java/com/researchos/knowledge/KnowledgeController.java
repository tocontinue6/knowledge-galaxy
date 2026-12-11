package com.researchos.knowledge;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.correction.dto.CorrectionHistoryResponse;
import com.researchos.knowledge.dto.BatchReviewRequest;
import com.researchos.knowledge.dto.BatchReviewResponse;
import com.researchos.knowledge.dto.ExtractKnowledgeRequest;
import com.researchos.knowledge.dto.KnowledgeCreateRequest;
import com.researchos.knowledge.dto.KnowledgeDuplicateItem;
import com.researchos.knowledge.dto.KnowledgeResponse;
import com.researchos.knowledge.dto.KnowledgeSourceResponse;
import com.researchos.knowledge.dto.KnowledgeUpdateRequest;
import com.researchos.knowledge.dto.ReviewRequest;
import com.researchos.task.TaskService;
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
 * 知识库接口：项目内 CRUD、AI 抽取、审核、来源。
 */
@Tag(name = "知识库")
@RestController
@RequestMapping("/api/v1")
public class KnowledgeController {

    private final KnowledgeService knowledgeService;
    private final KnowledgeExtractionService extractionService;
    private final KnowledgeDedupReviewService dedupReviewService;
    private final TaskService taskService;

    public KnowledgeController(KnowledgeService knowledgeService,
                               KnowledgeExtractionService extractionService,
                               KnowledgeDedupReviewService dedupReviewService,
                               TaskService taskService) {
        this.knowledgeService = knowledgeService;
        this.extractionService = extractionService;
        this.dedupReviewService = dedupReviewService;
        this.taskService = taskService;
    }

    @Operation(summary = "项目知识列表")
    @WebLog
    @GetMapping("/projects/{projectId}/knowledge")
    public Result<PageResult<KnowledgeResponse>> listByProject(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String knowledgeType,
            @RequestParam(required = false) String reviewStatus,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(knowledgeService.listByProject(projectId, principal.userId(),
                principal.roleCode(), keyword, knowledgeType, reviewStatus, pageNum, pageSize));
    }

    @Operation(summary = "全局知识列表")
    @WebLog
    @GetMapping("/knowledge")
    public Result<PageResult<KnowledgeResponse>> listGlobal(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String knowledgeType,
            @RequestParam(required = false) String reviewStatus,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(knowledgeService.listGlobal(principal.userId(), principal.roleCode(),
                projectId, keyword, knowledgeType, reviewStatus, pageNum, pageSize));
    }

    @Operation(summary = "手工创建知识（默认待审核）")
    @WebLog
    @PostMapping("/projects/{projectId}/knowledge")
    public Result<KnowledgeResponse> create(@AuthenticationPrincipal AuthPrincipal principal,
                                            @PathVariable Long projectId,
                                            @Valid @RequestBody KnowledgeCreateRequest request) {
        return Result.success(knowledgeService.create(projectId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "从文献抽取候选知识（异步任务）")
    @WebLog
    @PostMapping("/projects/{projectId}/knowledge/extract")
    public Result<?> extract(@AuthenticationPrincipal AuthPrincipal principal,
                             @PathVariable Long projectId,
                             @Valid @RequestBody ExtractKnowledgeRequest request) {
        return Result.success(taskService.toResponse(extractionService.requestExtraction(projectId,
                request.paperId(), principal.userId(), principal.roleCode())));
    }

    @Operation(summary = "批量审核知识（仅处理待审核条目）")
    @WebLog
    @PostMapping("/projects/{projectId}/knowledge/batch-review")
    public Result<BatchReviewResponse> batchReview(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @Valid @RequestBody BatchReviewRequest request) {
        return Result.success(knowledgeService.batchReview(projectId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "重复知识候选列表（status=MERGED 时返回已合并节点）")
    @WebLog
    @GetMapping("/projects/{projectId}/knowledge/duplicates")
    public Result<List<KnowledgeDuplicateItem>> duplicates(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId,
            @RequestParam(required = false) String status) {
        return Result.success(dedupReviewService.listDuplicates(projectId, principal.userId(),
                principal.roleCode(), status));
    }

    @Operation(summary = "确认重复知识合并到主节点（只追加来源证据，不迁移关系）")
    @WebLog
    @PostMapping("/knowledge/{id}/dedup/confirm")
    public Result<KnowledgeResponse> confirmDuplicate(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        return Result.success(dedupReviewService.confirmMerge(id, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "保留独立节点，清除重复指向")
    @WebLog
    @PostMapping("/knowledge/{id}/dedup/dismiss")
    public Result<KnowledgeResponse> dismissDuplicate(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        return Result.success(dedupReviewService.dismiss(id, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "撤销重复知识合并")
    @WebLog
    @PostMapping("/knowledge/{id}/dedup/undo")
    public Result<KnowledgeResponse> undoDuplicateMerge(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        return Result.success(dedupReviewService.undoMerge(id, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "知识详情（含来源）")
    @WebLog
    @GetMapping("/knowledge/{id}")
    public Result<KnowledgeResponse> get(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long id) {
        return Result.success(knowledgeService.get(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "编辑知识内容")
    @WebLog
    @PutMapping("/knowledge/{id}")
    public Result<KnowledgeResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
                                            @PathVariable Long id,
                                            @Valid @RequestBody KnowledgeUpdateRequest request) {
        return Result.success(knowledgeService.update(id, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "知识纠错历史")
    @WebLog
    @GetMapping("/knowledge/{id}/history")
    public Result<List<CorrectionHistoryResponse>> history(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        return Result.success(knowledgeService.correctionHistory(id, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "删除知识")
    @WebLog
    @DeleteMapping("/knowledge/{id}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal,
                               @PathVariable Long id) {
        knowledgeService.delete(id, principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "审核通过")
    @WebLog
    @PostMapping("/knowledge/{id}/approve")
    public Result<KnowledgeResponse> approve(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable Long id,
                                             @RequestBody(required = false) ReviewRequest request) {
        String note = request == null ? null : request.note();
        return Result.success(knowledgeService.approve(id, principal.userId(), principal.roleCode(), note));
    }

    @Operation(summary = "审核驳回（必须填原因）")
    @WebLog
    @PostMapping("/knowledge/{id}/reject")
    public Result<KnowledgeResponse> reject(@AuthenticationPrincipal AuthPrincipal principal,
                                            @PathVariable Long id,
                                            @RequestBody(required = false) ReviewRequest request) {
        String note = request == null ? null : request.note();
        return Result.success(knowledgeService.reject(id, principal.userId(), principal.roleCode(), note));
    }

    @Operation(summary = "知识来源证据")
    @WebLog
    @GetMapping("/knowledge/{id}/sources")
    public Result<List<KnowledgeSourceResponse>> sources(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @PathVariable Long id) {
        return Result.success(knowledgeService.sources(id, principal.userId(), principal.roleCode()));
    }
}
