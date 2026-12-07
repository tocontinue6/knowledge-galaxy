package com.researchos.literature;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.literature.dto.CitationIntentCorrectRequest;
import com.researchos.literature.dto.CitationIntentHistoryResponse;
import com.researchos.literature.dto.CitationIntentResult;
import com.researchos.literature.dto.PaperReferenceResponse;
import com.researchos.literature.dto.ReferenceExtractionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 参考文献自动抽取接口。与 PaperEnhancementController 同包独立存在，
 * 复用同一套访问控制与引用关系存储，不修改已有增强接口。
 */
@Tag(name = "参考文献抽取")
@RestController
@RequestMapping("/api/v1")
public class PaperReferenceExtractionController {

    private final ReferenceExtractionService extractionService;
    private final CitationIntentService citationIntentService;

    public PaperReferenceExtractionController(ReferenceExtractionService extractionService,
                                              CitationIntentService citationIntentService) {
        this.extractionService = extractionService;
        this.citationIntentService = citationIntentService;
    }

    @Operation(summary = "从正文自动抽取参考文献")
    @WebLog
    @PostMapping("/papers/{id}/references/extract")
    public Result<ReferenceExtractionResponse> extract(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long id) {
        int created = extractionService.extract(id, principal.userId(), principal.roleCode());
        return Result.success(new ReferenceExtractionResponse(created));
    }

    @Operation(summary = "AI 分析引用目的（每次最多 20 条待分析引用）")
    @WebLog
    @PostMapping("/papers/{id}/references/analyze")
    public Result<CitationIntentResult> analyze(@AuthenticationPrincipal AuthPrincipal principal,
                                                @PathVariable Long id) {
        return Result.success(citationIntentService.analyze(id, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "人工纠错引用意图（记录修改前后历史）")
    @WebLog
    @PutMapping("/papers/{id}/references/{referenceId}/intent")
    public Result<PaperReferenceResponse> correct(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long id,
                                                  @PathVariable Long referenceId,
                                                  @RequestBody CitationIntentCorrectRequest request) {
        return Result.success(citationIntentService.correct(id, referenceId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "引用意图纠错历史")
    @WebLog
    @GetMapping("/papers/{id}/references/{referenceId}/history")
    public Result<List<CitationIntentHistoryResponse>> history(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id,
            @PathVariable Long referenceId) {
        return Result.success(citationIntentService.history(id, referenceId, principal.userId(),
                principal.roleCode()));
    }
}
