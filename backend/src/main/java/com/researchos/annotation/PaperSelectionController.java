package com.researchos.annotation;

import com.researchos.annotation.dto.PaperAssistRequest;
import com.researchos.annotation.dto.PaperAssistResponse;
import com.researchos.annotation.dto.SelectionKnowledgeRequest;
import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.knowledge.dto.KnowledgeResponse;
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
 * 阅读器选中文本接口：AI 处理与保存为知识。
 * 保存为知识是写操作，要求文献与项目都在当前用户权限范围内。
 */
@Tag(name = "阅读器选中文本")
@RestController
@RequestMapping("/api/v1")
public class PaperSelectionController {

    private final PaperSelectionService selectionService;

    public PaperSelectionController(PaperSelectionService selectionService) {
        this.selectionService = selectionService;
    }

    @Operation(summary = "选中文本 AI 处理（EXPLAIN / SUMMARIZE / TRANSLATE / ASK）")
    @WebLog
    @PostMapping("/papers/{id}/assist")
    public Result<PaperAssistResponse> assist(@AuthenticationPrincipal AuthPrincipal principal,
                                              @PathVariable Long id,
                                              @Valid @RequestBody PaperAssistRequest request) {
        return Result.success(selectionService.assist(id, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "保存选中文本为项目知识（待审核）")
    @WebLog
    @PostMapping("/projects/{projectId}/papers/{paperId}/selection-knowledge")
    public Result<KnowledgeResponse> saveSelectionKnowledge(@AuthenticationPrincipal AuthPrincipal principal,
                                                            @PathVariable Long projectId,
                                                            @PathVariable Long paperId,
                                                            @Valid @RequestBody SelectionKnowledgeRequest request) {
        return Result.success(selectionService.saveSelectionKnowledge(projectId, paperId,
                principal.userId(), principal.roleCode(), request));
    }
}
