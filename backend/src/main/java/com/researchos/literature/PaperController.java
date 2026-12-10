package com.researchos.literature;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.literature.dto.GlobalPaperItem;
import com.researchos.literature.dto.OutlineItem;
import com.researchos.literature.dto.PaperPageResponse;
import com.researchos.literature.dto.PaperParagraphResponse;
import com.researchos.literature.dto.PaperResponse;
import com.researchos.literature.dto.PaperUpdateRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 文献接口：全局列表、详情、单页文本、目录、元数据编辑、按文件查询。
 */
@Tag(name = "文献")
@RestController
@RequestMapping("/api/v1")
public class PaperController {

    private final PaperService paperService;
    private final ProjectPaperService projectPaperService;

    public PaperController(PaperService paperService, ProjectPaperService projectPaperService) {
        this.paperService = paperService;
        this.projectPaperService = projectPaperService;
    }

    @Operation(summary = "全局文献列表（仅返回有权限的）")
    @WebLog
    @GetMapping("/papers")
    public Result<PageResult<GlobalPaperItem>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(defaultValue = "1") int pageNum,
                                                    @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(projectPaperService.listGlobal(principal.userId(), principal.roleCode(),
                keyword, pageNum, pageSize));
    }

    @Operation(summary = "文献详情")
    @WebLog
    @GetMapping("/papers/{id}")
    public Result<PaperResponse> get(@AuthenticationPrincipal AuthPrincipal principal,
                                     @PathVariable Long id) {
        return Result.success(paperService.get(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "DOCX 段落列表（段落序号、标题路径与正文）")
    @WebLog
    @GetMapping("/papers/{id}/paragraphs")
    public Result<List<PaperParagraphResponse>> paragraphs(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        return Result.success(paperService.paragraphs(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "人工修正文献元数据")    @WebLog
    @PutMapping("/papers/{id}")
    public Result<PaperResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
                                        @PathVariable Long id,
                                        @Valid @RequestBody PaperUpdateRequest request) {
        return Result.success(paperService.updateMetadata(id, principal.userId(), principal.roleCode(),
                request));
    }

    @Operation(summary = "文献单页文本（页码为 PDF 物理页）")
    @WebLog
    @GetMapping("/papers/{id}/pages/{pageNumber}")
    public Result<PaperPageResponse> page(@AuthenticationPrincipal AuthPrincipal principal,
                                          @PathVariable Long id,
                                          @PathVariable int pageNumber) {
        return Result.success(paperService.page(id, pageNumber, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "阅读器目录")
    @WebLog
    @GetMapping("/papers/{id}/outline")
    public Result<List<OutlineItem>> outline(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable Long id) {
        return Result.success(paperService.outline(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "按文件查询已解析文献")
    @WebLog
    @GetMapping("/files/{fileId}/paper")
    public Result<PaperResponse> byFile(@AuthenticationPrincipal AuthPrincipal principal,
                                        @PathVariable Long fileId) {
        return Result.success(paperService.findByFile(fileId, principal.userId(), principal.roleCode()));
    }
}
