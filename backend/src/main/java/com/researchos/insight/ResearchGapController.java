package com.researchos.insight;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.correction.dto.CorrectionHistoryResponse;
import com.researchos.insight.dto.ResearchGapCreateRequest;
import com.researchos.insight.dto.ResearchGapResponse;
import com.researchos.insight.dto.ResearchGapUpdateRequest;
import com.researchos.knowledge.dto.ReviewRequest;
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
 * 前沿科研空白分析接口。
 */
@Tag(name = "科研空白分析")
@RestController
@RequestMapping("/api/v1")
public class ResearchGapController {

    private final ResearchGapService gapService;

    public ResearchGapController(ResearchGapService gapService) {
        this.gapService = gapService;
    }

    @Operation(summary = "项目科研空白列表")
    @WebLog
    @GetMapping("/projects/{projectId}/research-gaps")
    public Result<List<ResearchGapResponse>> list(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam(required = false) String status) {
        return Result.success(gapService.list(projectId, principal.userId(), principal.roleCode(), status));
    }

    @Operation(summary = "运行科研空白分析（基于正式论文图谱、已审核知识与文献摘要）")
    @WebLog
    @PostMapping("/projects/{projectId}/research-gaps/analyze")
    public Result<List<ResearchGapResponse>> analyze(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId) {
        return Result.success(gapService.analyze(projectId, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "手工记录科研空白")
    @WebLog
    @PostMapping("/projects/{projectId}/research-gaps")
    public Result<ResearchGapResponse> create(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @Valid @RequestBody ResearchGapCreateRequest request) {
        return Result.success(gapService.create(projectId, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "科研空白详情")
    @WebLog
    @GetMapping("/research-gaps/{id}")
    public Result<ResearchGapResponse> get(@AuthenticationPrincipal AuthPrincipal principal,
                                           @PathVariable Long id) {
        return Result.success(gapService.get(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "编辑科研空白")
    @WebLog
    @PutMapping("/research-gaps/{id}")
    public Result<ResearchGapResponse> update(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody ResearchGapUpdateRequest request) {
        return Result.success(gapService.update(id, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "科研空白纠错历史")
    @WebLog
    @GetMapping("/research-gaps/{id}/history")
    public Result<List<CorrectionHistoryResponse>> history(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        return Result.success(gapService.history(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "删除科研空白")
    @WebLog
    @DeleteMapping("/research-gaps/{id}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        gapService.delete(id, principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "确认科研空白")
    @WebLog
    @PostMapping("/research-gaps/{id}/approve")
    public Result<ResearchGapResponse> approve(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) ReviewRequest request) {
        String note = request == null ? null : request.note();
        return Result.success(gapService.review(id, principal.userId(), principal.roleCode(), "APPROVED", note));
    }

    @Operation(summary = "驳回科研空白（必须填原因）")
    @WebLog
    @PostMapping("/research-gaps/{id}/reject")
    public Result<ResearchGapResponse> reject(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) ReviewRequest request) {
        String note = request == null ? null : request.note();
        return Result.success(gapService.review(id, principal.userId(), principal.roleCode(), "REJECTED", note));
    }

    @Operation(summary = "归档科研空白")
    @WebLog
    @PostMapping("/research-gaps/{id}/archive")
    public Result<ResearchGapResponse> archive(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id) {
        return Result.success(gapService.review(id, principal.userId(), principal.roleCode(), "ARCHIVED", null));
    }
}
