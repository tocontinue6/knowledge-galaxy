package com.researchos.literature;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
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

/**
 * 文献导入接口：按 DOI / 链接 / 手工元数据创建文献并关联到项目。
 */
@Tag(name = "文献导入")
@RestController
@RequestMapping("/api/v1")
public class PaperImportController {

    private final PaperImportService paperImportService;

    public PaperImportController(PaperImportService paperImportService) {
        this.paperImportService = paperImportService;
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
}
