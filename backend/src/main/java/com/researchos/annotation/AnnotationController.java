package com.researchos.annotation;

import com.researchos.annotation.dto.AnnotationCreateRequest;
import com.researchos.annotation.dto.AnnotationResponse;
import com.researchos.annotation.dto.AnnotationUpdateRequest;
import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * PDF 批注接口：按用户隔离，读写都先校验文献可见性。
 * 列表不传 pageNumber 时返回该文献下当前用户的全部批注，供阅读器侧栏展示；
 * 支持按类型、来源与标签筛选。
 */
@Tag(name = "PDF 批注")
@RestController
@RequestMapping("/api/v1")
public class AnnotationController {

    private final AnnotationService annotationService;

    public AnnotationController(AnnotationService annotationService) {
        this.annotationService = annotationService;
    }

    @Operation(summary = "批注列表（可按页码、类型、来源、标签过滤）")
    @WebLog
    @GetMapping("/papers/{id}/annotations")
    public Result<List<AnnotationResponse>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long id,
                                                 @RequestParam(required = false) Integer pageNumber,
                                                 @RequestParam(required = false) String type,
                                                 @RequestParam(required = false) String source,
                                                 @RequestParam(required = false) String tag) {
        return Result.success(annotationService.list(id, pageNumber, type, source, tag,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "新增批注（六类：高亮/下划线/文字批注/便签/区域框选/墨迹）")
    @WebLog
    @PostMapping("/papers/{id}/annotations")
    public Result<AnnotationResponse> create(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable Long id,
                                             @Valid @RequestBody AnnotationCreateRequest request) {
        return Result.success(annotationService.create(id, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "修改批注内容、颜色与标签")
    @WebLog
    @PutMapping("/annotations/{annotationId}")
    public Result<AnnotationResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable Long annotationId,
                                             @Valid @RequestBody AnnotationUpdateRequest request) {
        return Result.success(annotationService.update(annotationId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "删除批注（软删除）")
    @WebLog
    @DeleteMapping("/annotations/{annotationId}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal,
                               @PathVariable Long annotationId) {
        annotationService.delete(annotationId, principal.userId(), principal.roleCode());
        return Result.success();
    }
}
