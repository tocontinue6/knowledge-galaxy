package com.researchos.links;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.links.dto.DocumentLinkResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 文献内链接接口：按类型分页读取已归档链接。
 */
@Tag(name = "文献内链接")
@RestController
@RequestMapping("/api/v1/papers/{paperId}/links")
public class DocumentLinkController {

    private final DocumentLinkService service;

    public DocumentLinkController(DocumentLinkService service) {
        this.service = service;
    }

    @Operation(summary = "文献内链接列表（可按 REFERENCE / DOI / URL 筛选）")
    @WebLog
    @GetMapping
    public Result<PageResult<DocumentLinkResponse>> list(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long paperId,
            @RequestParam(required = false) String linkType,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(service.list(paperId, linkType, pageNum, pageSize,
                principal.userId(), principal.roleCode()));
    }
}
