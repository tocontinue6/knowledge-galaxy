package com.researchos.translation;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.translation.dto.TranslationResponse;
import com.researchos.translation.dto.TranslationSegmentResponse;
import com.researchos.translation.dto.TranslationStartResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 全文翻译接口：列已译版本、分页读取双语段落、断点续译。
 * 所有接口都校验文献访问权限，越权返回 40300。
 */
@Tag(name = "全文翻译")
@RestController
@RequestMapping("/api/v1/papers/{paperId}/translations")
public class TranslationController {

    private final DocumentTranslationService service;

    public TranslationController(DocumentTranslationService service) {
        this.service = service;
    }

    @Operation(summary = "按目标语言列出已译版本")
    @WebLog
    @GetMapping
    public Result<List<TranslationResponse>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long paperId) {
        return Result.success(service.list(paperId, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "分页读取双语段落（单页上限 200 段）")
    @WebLog
    @GetMapping("/{translationId}/segments")
    public Result<PageResult<TranslationSegmentResponse>> segments(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long paperId,
            @PathVariable Long translationId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "50") int pageSize) {
        return Result.success(service.segments(paperId, translationId, pageNum, pageSize,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "断点续译：从最后完成的段落继续")
    @WebLog
    @PostMapping("/{translationId}/resume")
    public Result<TranslationStartResult> resume(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long paperId,
                                                 @PathVariable Long translationId) {
        return Result.success(service.resume(paperId, translationId, principal.userId(),
                principal.roleCode()));
    }
}
