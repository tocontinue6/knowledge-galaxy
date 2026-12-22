package com.researchos.integration.zotero.controller;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.integration.zotero.dto.ZoteroImportJobDetailResponse;
import com.researchos.integration.zotero.dto.ZoteroImportJobResponse;
import com.researchos.integration.zotero.dto.ZoteroImportRequest;
import com.researchos.integration.zotero.dto.ZoteroImportStartResponse;
import com.researchos.integration.zotero.service.ZoteroImportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
 * Zotero 导入任务接口：创建批次、查看进度与逐条结果、取消与失败重试。
 * 所有接口需登录，批次按当前用户隔离，项目创建接口额外校验项目归属。
 */
@Tag(name = "Zotero 导入")
@RestController
@RequestMapping("/api/v1")
public class ZoteroImportController {

    private final ZoteroImportService importService;

    public ZoteroImportController(ZoteroImportService importService) {
        this.importService = importService;
    }

    @Operation(summary = "创建 Zotero 导入任务")
    @WebLog
    @PostMapping("/projects/{projectId}/zotero/import")
    public Result<ZoteroImportStartResponse> start(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @PathVariable Long projectId,
                                                   @Valid @RequestBody ZoteroImportRequest request) {
        return Result.success(importService.start(principal.userId(), projectId,
                principal.roleCode(), request));
    }

    @Operation(summary = "项目下的 Zotero 导入批次列表")
    @WebLog
    @GetMapping("/projects/{projectId}/zotero/import-jobs")
    public Result<List<ZoteroImportJobResponse>> listJobs(@AuthenticationPrincipal AuthPrincipal principal,
                                                          @PathVariable Long projectId) {
        return Result.success(importService.listJobs(principal.userId(), projectId, principal.roleCode()));
    }

    @Operation(summary = "导入批次详情（进度与逐条结果）")
    @WebLog
    @GetMapping("/zotero/import-jobs/{jobId}")
    public Result<ZoteroImportJobDetailResponse> detail(@AuthenticationPrincipal AuthPrincipal principal,
                                                        @PathVariable Long jobId,
                                                        @RequestParam(required = false) Integer page,
                                                        @RequestParam(required = false) Integer pageSize) {
        return Result.success(importService.jobDetail(principal.userId(), jobId, page, pageSize));
    }

    @Operation(summary = "取消进行中的导入任务")
    @WebLog
    @PostMapping("/zotero/import-jobs/{jobId}/cancel")
    public Result<ZoteroImportJobResponse> cancel(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long jobId) {
        return Result.success(importService.cancel(principal.userId(), jobId));
    }

    @Operation(summary = "仅重试失败条目")
    @WebLog
    @PostMapping("/zotero/import-jobs/{jobId}/retry-failed")
    public Result<ZoteroImportJobResponse> retryFailed(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long jobId) {
        return Result.success(importService.retryFailed(principal.userId(), jobId));
    }
}
