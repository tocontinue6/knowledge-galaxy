package com.researchos.papergraph;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.papergraph.dto.PaperGraphApproveRequest;
import com.researchos.papergraph.dto.PaperGraphChangeLogResponse;
import com.researchos.papergraph.dto.PaperGraphDetailResponse;
import com.researchos.papergraph.dto.PaperGraphDetailResponse.EvidenceItem;
import com.researchos.papergraph.dto.PaperGraphDetailResponse.NodeItem;
import com.researchos.papergraph.dto.PaperGraphDetailResponse.RelationItem;
import com.researchos.papergraph.dto.PaperGraphDiffResponse;
import com.researchos.papergraph.dto.PaperGraphDraftSummaryResponse;
import com.researchos.papergraph.dto.PaperGraphEvidenceRequest;
import com.researchos.papergraph.dto.PaperGraphNodeRequest;
import com.researchos.papergraph.dto.PaperGraphRelationRequest;
import com.researchos.papergraph.dto.PaperGraphValidationResponse;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 单篇论文知识图谱审核与正式图谱接口（阶段 4）：
 * 整图草稿查询/编辑/校验/审核、正式图谱查询/自动保存编辑、修改记录与草稿差异。
 */
@Tag(name = "单篇论文图谱审核与正式图谱")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/paper-graph")
public class PaperGraphReviewController {

    private final PaperGraphReviewService reviewService;

    public PaperGraphReviewController(PaperGraphReviewService reviewService) {
        this.reviewService = reviewService;
    }

    // ------------------------------------------------------------------ 草稿查询

    @Operation(summary = "当前论文的单篇图谱草稿列表")
    @WebLog
    @GetMapping("/papers/{paperId}/drafts")
    public Result<List<PaperGraphDraftSummaryResponse>> listDrafts(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId) {
        return Result.success(reviewService.listDrafts(projectId, paperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "当前论文最新单篇图谱草稿详情（无草稿返回 null）")
    @WebLog
    @GetMapping("/papers/{paperId}/drafts/latest")
    public Result<PaperGraphDetailResponse> latestDraft(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId) {
        return Result.success(reviewService.latestDraft(projectId, paperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "单篇图谱草稿整图详情")
    @WebLog
    @GetMapping("/drafts/{draftId}")
    public Result<PaperGraphDetailResponse> draftDetail(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long draftId) {
        return Result.success(reviewService.getDraftDetail(projectId, draftId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "草稿整图审核校验结果（errors 阻止审核通过，warnings 为提示）")
    @WebLog
    @GetMapping("/drafts/{draftId}/validation")
    public Result<PaperGraphValidationResponse> validateDraft(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long draftId) {
        return Result.success(reviewService.validateDraft(projectId, draftId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "新草稿与当前正式图谱的差异（AI 重新分析不覆盖正式图谱）")
    @WebLog
    @GetMapping("/drafts/{draftId}/diff")
    public Result<PaperGraphDiffResponse> draftDiff(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long draftId) {
        return Result.success(reviewService.diffDraftWithFormal(projectId, draftId,
                principal.userId(), principal.roleCode()));
    }

    // ------------------------------------------------------------------ 草稿编辑

    @Operation(summary = "新增草稿节点")
    @WebLog
    @PostMapping("/drafts/{draftId}/nodes")
    public Result<NodeItem> createDraftNode(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long draftId,
            @RequestBody PaperGraphNodeRequest request) {
        return Result.success(reviewService.createDraftNode(projectId, draftId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "编辑草稿节点（层级/内容/类型/实验数据等，字段为空保持原值）")
    @WebLog
    @PutMapping("/drafts/{draftId}/nodes/{nodeId}")
    public Result<NodeItem> updateDraftNode(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long draftId, @PathVariable Long nodeId,
            @RequestBody PaperGraphNodeRequest request) {
        return Result.success(reviewService.updateDraftNode(projectId, draftId, nodeId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "删除草稿节点及其子树、关联关系与证据")
    @WebLog
    @DeleteMapping("/drafts/{draftId}/nodes/{nodeId}")
    public Result<List<Long>> deleteDraftNode(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long draftId, @PathVariable Long nodeId) {
        return Result.success(reviewService.deleteDraftNode(projectId, draftId, nodeId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "新增草稿重要语义关联（必须受控六类且带证据）")
    @WebLog
    @PostMapping("/drafts/{draftId}/relations")
    public Result<RelationItem> createDraftRelation(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long draftId,
            @RequestBody PaperGraphRelationRequest request) {
        return Result.success(reviewService.createDraftRelation(projectId, draftId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "编辑草稿重要语义关联")
    @WebLog
    @PutMapping("/drafts/{draftId}/relations/{relationId}")
    public Result<RelationItem> updateDraftRelation(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long draftId,
            @PathVariable Long relationId,
            @RequestBody PaperGraphRelationRequest request) {
        return Result.success(reviewService.updateDraftRelation(projectId, draftId, relationId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "删除草稿重要语义关联及其证据")
    @WebLog
    @DeleteMapping("/drafts/{draftId}/relations/{relationId}")
    public Result<Void> deleteDraftRelation(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long draftId,
            @PathVariable Long relationId) {
        reviewService.deleteDraftRelation(projectId, draftId, relationId,
                principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "新增草稿证据（绑定节点或关系）")
    @WebLog
    @PostMapping("/drafts/{draftId}/evidence")
    public Result<EvidenceItem> createDraftEvidence(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long draftId,
            @RequestBody PaperGraphEvidenceRequest request) {
        return Result.success(reviewService.createDraftEvidence(projectId, draftId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "编辑草稿证据")
    @WebLog
    @PutMapping("/drafts/{draftId}/evidence/{evidenceId}")
    public Result<EvidenceItem> updateDraftEvidence(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long draftId,
            @PathVariable Long evidenceId,
            @RequestBody PaperGraphEvidenceRequest request) {
        return Result.success(reviewService.updateDraftEvidence(projectId, draftId, evidenceId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "删除草稿证据")
    @WebLog
    @DeleteMapping("/drafts/{draftId}/evidence/{evidenceId}")
    public Result<Void> deleteDraftEvidence(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long draftId,
            @PathVariable Long evidenceId) {
        reviewService.deleteDraftEvidence(projectId, draftId, evidenceId,
                principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "整图审核通过，草稿成为正式图谱（已有正式图谱时修订号递增）")
    @WebLog
    @PostMapping("/drafts/{draftId}/approve")
    public Result<PaperGraphDetailResponse> approveDraft(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long draftId,
            @RequestBody(required = false) PaperGraphApproveRequest request) {
        String note = request == null ? null : request.note();
        return Result.success(reviewService.approveDraft(projectId, draftId,
                principal.userId(), principal.roleCode(), note));
    }

    // ------------------------------------------------------------------ 正式图谱

    @Operation(summary = "当前论文正式图谱详情（尚未审核通过返回 null）")
    @WebLog
    @GetMapping("/papers/{paperId}/formal")
    public Result<PaperGraphDetailResponse> formalDetail(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId) {
        return Result.success(reviewService.getFormal(projectId, paperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "正式图谱修改记录（含整图审核通过与后续自动保存编辑）")
    @WebLog
    @GetMapping("/papers/{paperId}/formal/changes")
    public Result<List<PaperGraphChangeLogResponse>> formalChanges(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId,
            @RequestParam(defaultValue = "200") int limit) {
        return Result.success(reviewService.listFormalChanges(projectId, paperId,
                principal.userId(), principal.roleCode(), limit));
    }

    @Operation(summary = "新增正式图谱节点（自动保存并记录修改）")
    @WebLog
    @PostMapping("/papers/{paperId}/formal/nodes")
    public Result<NodeItem> createFormalNode(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId,
            @RequestBody PaperGraphNodeRequest request) {
        return Result.success(reviewService.createFormalNode(projectId, paperId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "编辑正式图谱节点（自动保存并记录修改）")
    @WebLog
    @PutMapping("/papers/{paperId}/formal/nodes/{nodeId}")
    public Result<NodeItem> updateFormalNode(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId, @PathVariable Long nodeId,
            @RequestBody PaperGraphNodeRequest request) {
        return Result.success(reviewService.updateFormalNode(projectId, paperId, nodeId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "删除正式图谱节点及其子树、关联关系与证据（自动保存并记录修改）")
    @WebLog
    @DeleteMapping("/papers/{paperId}/formal/nodes/{nodeId}")
    public Result<List<Long>> deleteFormalNode(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId, @PathVariable Long nodeId) {
        return Result.success(reviewService.deleteFormalNode(projectId, paperId, nodeId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "新增正式图谱语义关联（自动保存并记录修改）")
    @WebLog
    @PostMapping("/papers/{paperId}/formal/relations")
    public Result<RelationItem> createFormalRelation(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId,
            @RequestBody PaperGraphRelationRequest request) {
        return Result.success(reviewService.createFormalRelation(projectId, paperId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "编辑正式图谱语义关联（自动保存并记录修改）")
    @WebLog
    @PutMapping("/papers/{paperId}/formal/relations/{relationId}")
    public Result<RelationItem> updateFormalRelation(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId,
            @PathVariable Long relationId,
            @RequestBody PaperGraphRelationRequest request) {
        return Result.success(reviewService.updateFormalRelation(projectId, paperId, relationId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "删除正式图谱语义关联及其证据（自动保存并记录修改）")
    @WebLog
    @DeleteMapping("/papers/{paperId}/formal/relations/{relationId}")
    public Result<Void> deleteFormalRelation(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId,
            @PathVariable Long relationId) {
        reviewService.deleteFormalRelation(projectId, paperId, relationId,
                principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "新增正式图谱证据（自动保存并记录修改）")
    @WebLog
    @PostMapping("/papers/{paperId}/formal/evidence")
    public Result<EvidenceItem> createFormalEvidence(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId,
            @RequestBody PaperGraphEvidenceRequest request) {
        return Result.success(reviewService.createFormalEvidence(projectId, paperId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "编辑正式图谱证据（自动保存并记录修改）")
    @WebLog
    @PutMapping("/papers/{paperId}/formal/evidence/{evidenceId}")
    public Result<EvidenceItem> updateFormalEvidence(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId,
            @PathVariable Long evidenceId,
            @RequestBody PaperGraphEvidenceRequest request) {
        return Result.success(reviewService.updateFormalEvidence(projectId, paperId, evidenceId,
                principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "删除正式图谱证据（自动保存并记录修改）")
    @WebLog
    @DeleteMapping("/papers/{paperId}/formal/evidence/{evidenceId}")
    public Result<Void> deleteFormalEvidence(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId, @PathVariable Long paperId,
            @PathVariable Long evidenceId) {
        reviewService.deleteFormalEvidence(projectId, paperId, evidenceId,
                principal.userId(), principal.roleCode());
        return Result.success();
    }
}
