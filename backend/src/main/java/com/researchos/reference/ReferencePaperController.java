package com.researchos.reference;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.reference.candidate.CandidateScreeningService;
import com.researchos.reference.candidate.CitingPaperService;
import com.researchos.reference.candidate.KnowledgeAssociationSearchService;
import com.researchos.reference.candidate.ReferenceIncludeService;
import com.researchos.reference.download.ReferenceDownloadService;
import com.researchos.reference.download.batch.ReferenceDownloadBatchService;
import com.researchos.reference.download.consistency.ReferenceDownloadConsistencyService;
import com.researchos.reference.dto.ReferenceAnalyzeRequest;
import com.researchos.reference.dto.ReferenceCitingSearchResponse;
import com.researchos.reference.dto.ReferenceConsistencyReportResponse;
import com.researchos.reference.dto.ReferenceDownloadBatchRequest;
import com.researchos.reference.dto.ReferenceDownloadTaskResponse;
import com.researchos.reference.dto.ReferenceExtractionResponse;
import com.researchos.reference.dto.ReferenceIncludeBatchResponse;
import com.researchos.reference.dto.ReferenceIncludeRequest;
import com.researchos.reference.dto.KnowledgeAssociationSearchResponse;
import com.researchos.reference.dto.KnowledgeSearchRequest;
import com.researchos.reference.dto.ReferencePaperResponse;
import com.researchos.reference.dto.ReferenceSearchBatchResponse;
import com.researchos.reference.dto.ReferenceSearchItemResponse;
import com.researchos.reference.dto.ReferenceSearchRequest;
import com.researchos.reference.search.ReferenceSearchService;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 引用论文接口：基于 GROBID 提取直接参考文献、多源学术检索、候选 AI 精筛与确认纳入。
 * 路径与旧文献增强接口 /api/v1/papers/{id}/references 隔离，避免语义冲突。
 */
@Tag(name = "引用论文")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/papers/{paperId}/reference-papers")
public class ReferencePaperController {

    private final ReferencePaperService referencePaperService;
    private final ReferenceSearchService referenceSearchService;
    private final ReferenceDownloadService referenceDownloadService;
    private final ReferenceDownloadBatchService referenceDownloadBatchService;
    private final ReferenceDownloadConsistencyService referenceDownloadConsistencyService;
    private final CitingPaperService citingPaperService;
    private final CandidateScreeningService candidateScreeningService;
    private final KnowledgeAssociationSearchService knowledgeAssociationSearchService;
    private final ReferenceIncludeService referenceIncludeService;
    private final TaskService taskService;

    public ReferencePaperController(ReferencePaperService referencePaperService,
                                    ReferenceSearchService referenceSearchService,
                                    ReferenceDownloadService referenceDownloadService,
                                    ReferenceDownloadBatchService referenceDownloadBatchService,
                                    ReferenceDownloadConsistencyService referenceDownloadConsistencyService,
                                    CitingPaperService citingPaperService,
                                    CandidateScreeningService candidateScreeningService,
                                    KnowledgeAssociationSearchService knowledgeAssociationSearchService,
                                    ReferenceIncludeService referenceIncludeService,
                                    TaskService taskService) {
        this.referencePaperService = referencePaperService;
        this.referenceSearchService = referenceSearchService;
        this.referenceDownloadService = referenceDownloadService;
        this.referenceDownloadBatchService = referenceDownloadBatchService;
        this.referenceDownloadConsistencyService = referenceDownloadConsistencyService;
        this.citingPaperService = citingPaperService;
        this.candidateScreeningService = candidateScreeningService;
        this.knowledgeAssociationSearchService = knowledgeAssociationSearchService;
        this.referenceIncludeService = referenceIncludeService;
        this.taskService = taskService;
    }

    @Operation(summary = "提取核心论文的直接参考文献（GROBID 全文本解析并入库）")
    @WebLog
    @PostMapping("/extract")
    public Result<ReferenceExtractionResponse> extract(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long projectId,
                                                       @PathVariable Long paperId) {
        return Result.success(referencePaperService.extract(projectId, paperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "已提取的引用文献列表")
    @WebLog
    @GetMapping
    public Result<List<ReferencePaperResponse>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @PathVariable Long projectId,
                                                     @PathVariable Long paperId) {
        return Result.success(referencePaperService.list(projectId, paperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "批量学术检索引用文献（Crossref / OpenAlex / Semantic Scholar / Unpaywall）")
    @WebLog
    @PostMapping("/search")
    public Result<ReferenceSearchBatchResponse> searchBatch(@AuthenticationPrincipal AuthPrincipal principal,
                                                            @PathVariable Long projectId,
                                                            @PathVariable Long paperId,
                                                            @RequestBody(required = false) ReferenceSearchRequest request) {
        List<Long> referenceIds = request == null ? null : request.referenceIds();
        return Result.success(referenceSearchService.searchBatch(projectId, paperId, referenceIds,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "单条引用文献学术检索")
    @WebLog
    @PostMapping("/{referenceId}/search")
    public Result<ReferenceSearchItemResponse> searchOne(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @PathVariable Long projectId,
                                                         @PathVariable Long paperId,
                                                         @PathVariable Long referenceId) {
        return Result.success(referenceSearchService.searchOne(projectId, paperId, referenceId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "向后追踪：检索引用核心论文的后续文献（OpenAlex cited_by 分页拉取与初筛）")
    @WebLog
    @PostMapping("/citing/search")
    public Result<ReferenceCitingSearchResponse> searchCiting(@AuthenticationPrincipal AuthPrincipal principal,
                                                              @PathVariable Long projectId,
                                                              @PathVariable Long paperId) {
        return Result.success(citingPaperService.searchCiting(projectId, paperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "基于核心论文正式知识节点多路检索候选论文（A/B/C/D 检索范围）")
    @WebLog
    @PostMapping("/knowledge-search")
    public Result<KnowledgeAssociationSearchResponse> searchByKnowledgeNodes(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @PathVariable Long paperId,
            @RequestBody(required = false) KnowledgeSearchRequest request) {
        List<Long> nodeIds = request == null ? null : request.nodeIds();
        return Result.success(knowledgeAssociationSearchService.search(projectId, paperId, nodeIds,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "AI 精筛候选论文：区分研究内容相关与研究方法相关（异步任务）")
    @WebLog
    @PostMapping("/screen")
    public Result<TaskResponse> screenCandidates(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long projectId,
                                                 @PathVariable Long paperId,
                                                 @RequestBody(required = false) ReferenceAnalyzeRequest request) {
        List<Long> candidateIds = request == null ? null : request.referenceIds();
        TaskRecord task = candidateScreeningService.requestScreening(projectId, paperId, candidateIds,
                principal.userId(), principal.roleCode());
        return Result.success(taskService.toResponse(task));
    }

    @Operation(summary = "确认纳入项目文献：勾选候选论文后下载/解析、去重并自动触发基础信息提取")
    @WebLog
    @PostMapping("/include")
    public Result<ReferenceIncludeBatchResponse> includeCandidates(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @PathVariable Long paperId,
            @RequestBody(required = false) ReferenceIncludeRequest request) {
        return Result.success(referenceIncludeService.includeBatch(projectId, paperId, request,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "下载单篇引用论文 PDF（查找来源、校验、保存并更新状态）")
    @WebLog
    @PostMapping("/{referenceId}/download")
    public Result<ReferencePaperResponse> download(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @PathVariable Long projectId,
                                                   @PathVariable Long paperId,
                                                   @PathVariable Long referenceId) {
        return Result.success(referenceDownloadService.download(projectId, paperId, referenceId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "发起引用论文后台批量下载任务（页面关闭后继续执行，前端轮询进度）")
    @WebLog
    @PostMapping("/download-batch")
    public Result<ReferenceDownloadTaskResponse> startDownloadBatch(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @PathVariable Long paperId,
            @RequestBody(required = false) ReferenceDownloadBatchRequest request) {
        List<Long> referenceIds = request == null ? null : request.referenceIds();
        return Result.success(referenceDownloadBatchService.requestBatch(projectId, paperId, referenceIds,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "查询当前核心论文进行中的批量下载任务")
    @WebLog
    @GetMapping("/download-batch/active")
    public Result<ReferenceDownloadTaskResponse> activeDownloadBatch(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @PathVariable Long paperId) {
        return Result.success(referenceDownloadBatchService.getActiveTask(projectId, paperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "查询批量下载任务进度与明细")
    @WebLog
    @GetMapping("/download-batch/{taskId}")
    public Result<ReferenceDownloadTaskResponse> getDownloadBatch(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @PathVariable Long paperId,
            @PathVariable Long taskId) {
        return Result.success(referenceDownloadBatchService.getTask(projectId, paperId, taskId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "重试批量下载任务中的失败条目")
    @WebLog
    @PostMapping("/download-batch/{taskId}/items/{itemId}/retry")
    public Result<ReferenceDownloadTaskResponse> retryDownloadBatchItem(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @PathVariable Long paperId,
            @PathVariable Long taskId,
            @PathVariable Long itemId) {
        return Result.success(referenceDownloadBatchService.retryItem(projectId, paperId, taskId, itemId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "检查引用论文文件与状态一致性")
    @WebLog
    @GetMapping("/consistency")
    public Result<ReferenceConsistencyReportResponse> checkConsistency(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @PathVariable Long paperId) {
        return Result.success(referenceDownloadConsistencyService.check(projectId, paperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "修复引用论文文件与状态一致性问题")
    @WebLog
    @PostMapping("/consistency/repair")
    public Result<ReferenceConsistencyReportResponse> repairConsistency(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @PathVariable Long paperId) {
        return Result.success(referenceDownloadConsistencyService.repair(projectId, paperId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "尝试将已获取全文升级为更高优先级来源版本（不降低当前版本）")
    @WebLog
    @PostMapping("/{referenceId}/version/upgrade")
    public Result<ReferencePaperResponse> upgradeReferenceVersion(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @PathVariable Long paperId,
            @PathVariable Long referenceId) {
        return Result.success(referenceDownloadService.upgradeVersion(projectId, paperId, referenceId,
                principal.userId(), principal.roleCode()).reference());
    }
}
