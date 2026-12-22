package com.researchos.reference;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.reference.dto.ReferenceReaderContextResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 文献阅读器辅助接口：读取某篇项目文献作为引用论文时，核心论文留下的引用上下文与摘要。
 */
@Tag(name = "引用论文")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/reference-reader-context")
public class ReferenceReaderContextController {

    private final ReferencePaperService referencePaperService;

    public ReferenceReaderContextController(ReferencePaperService referencePaperService) {
        this.referencePaperService = referencePaperService;
    }

    @Operation(summary = "查询阅读论文对应的引用上下文与摘要（仅引用论文下载文件有数据）")
    @WebLog
    @GetMapping
    public Result<ReferenceReaderContextResponse> readerContext(@AuthenticationPrincipal AuthPrincipal principal,
                                                                @PathVariable Long projectId,
                                                                @RequestParam Long paperId) {
        return Result.success(referencePaperService.getReaderContext(projectId, paperId,
                principal.userId(), principal.roleCode()));
    }
}
