package com.researchos.literature;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.ratelimit.RateLimiter;
import com.researchos.common.result.Result;
import com.researchos.literature.dto.DoiImportRequest;
import com.researchos.literature.dto.DoiImportResponse;
import com.researchos.literature.dto.IdentifierImportRequest;
import com.researchos.literature.dto.IdentifierImportResponse;
import com.researchos.literature.dto.PaperImportRequest;
import com.researchos.literature.dto.PaperImportResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * 文献导入接口：按 DOI / 链接 / 手工元数据创建文献并关联到项目。
 */
@Tag(name = "文献导入")
@RestController
@RequestMapping("/api/v1")
public class PaperImportController {

    private final PaperImportService paperImportService;
    private final IdentifierImportService identifierImportService;
    private final RateLimiter rateLimiter;

    public PaperImportController(PaperImportService paperImportService,
                                 IdentifierImportService identifierImportService,
                                 RateLimiter rateLimiter) {
        this.paperImportService = paperImportService;
        this.identifierImportService = identifierImportService;
        this.rateLimiter = rateLimiter;
    }

    @Operation(summary = "导入文献到项目（同 DOI 或同标题返回 40900 并附 duplicatePaperId）")
    @WebLog
    @PostMapping("/projects/{projectId}/papers/import")
    public Result<PaperImportResponse> importPaper(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @PathVariable Long projectId,
                                                   @Valid @RequestBody PaperImportRequest request) {
        return Result.success(paperImportService.importPaper(projectId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "按 DOI 快速导入文献（检索元数据并尝试下载开放获取 PDF）")
    @WebLog
    @PostMapping("/projects/{projectId}/papers/doi-import")
    public Result<DoiImportResponse> importByDoi(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long projectId,
                                                 @Valid @RequestBody DoiImportRequest request) {
        rateLimiter.check("rate:doi-import:" + principal.userId(), 10, Duration.ofMinutes(1));
        return Result.success(identifierImportService.importByDoi(projectId, principal.userId(),
                principal.roleCode(), request.folderId(), request.doi()));
    }

    @Operation(summary = "按标识符批量导入文献（DOI / PMID / arXiv / ISBN / ADS）")
    @WebLog
    @PostMapping("/projects/{projectId}/papers/identifier-import")
    public Result<IdentifierImportResponse> importByIdentifiers(@AuthenticationPrincipal AuthPrincipal principal,
                                                                @PathVariable Long projectId,
                                                                @Valid @RequestBody IdentifierImportRequest request) {
        rateLimiter.check("rate:identifier-import:" + principal.userId(), 10, Duration.ofMinutes(1));
        return Result.success(identifierImportService.importIdentifiers(projectId, principal.userId(),
                principal.roleCode(), request.folderId(), request.identifiers()));
    }
}
