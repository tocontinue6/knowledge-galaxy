package com.researchos.literature;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.literature.dto.CitationResponse;
import com.researchos.literature.dto.PaperReferenceCreateRequest;
import com.researchos.literature.dto.PaperReferenceResponse;
import com.researchos.literature.dto.PaperVersionCreateRequest;
import com.researchos.literature.dto.PaperVersionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 文献增强接口：引用格式生成、引用关系维护、版本档案维护。
 * 所有接口都以文献身份鉴权，复用 PaperService.requireAccessible。
 */
@Tag(name = "文献增强")
@RestController
@RequestMapping("/api/v1")
public class PaperEnhancementController {

    private final PaperEnhancementService enhancementService;

    public PaperEnhancementController(PaperEnhancementService enhancementService) {
        this.enhancementService = enhancementService;
    }

    @Operation(summary = "生成格式化引用文本（GB_T_7714 / APA / IEEE）")
    @WebLog
    @GetMapping("/papers/{id}/citation")
    public Result<CitationResponse> citation(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable Long id,
                                             @RequestParam(defaultValue = "GB_T_7714") String format) {
        return Result.success(enhancementService.citation(id, principal.userId(), principal.roleCode(), format));
    }

    @Operation(summary = "引用关系列表")
    @WebLog
    @GetMapping("/papers/{id}/references")
    public Result<List<PaperReferenceResponse>> references(@AuthenticationPrincipal AuthPrincipal principal,
                                                           @PathVariable Long id) {
        return Result.success(enhancementService.listReferences(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "新增引用关系")
    @WebLog
    @PostMapping("/papers/{id}/references")
    public Result<PaperReferenceResponse> addReference(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long id,
                                                       @Valid @RequestBody PaperReferenceCreateRequest request) {
        return Result.success(enhancementService.addReference(id, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "删除引用关系")
    @WebLog
    @DeleteMapping("/papers/{id}/references/{referenceId}")
    public Result<Void> deleteReference(@AuthenticationPrincipal AuthPrincipal principal,
                                        @PathVariable Long id,
                                        @PathVariable Long referenceId) {
        enhancementService.deleteReference(id, referenceId, principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "版本档案列表")
    @WebLog
    @GetMapping("/papers/{id}/versions")
    public Result<List<PaperVersionResponse>> versions(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long id) {
        return Result.success(enhancementService.listVersions(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "新增版本档案")
    @WebLog
    @PostMapping("/papers/{id}/versions")
    public Result<PaperVersionResponse> addVersion(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @PathVariable Long id,
                                                   @Valid @RequestBody PaperVersionCreateRequest request) {
        return Result.success(enhancementService.addVersion(id, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "删除版本档案")
    @WebLog
    @DeleteMapping("/papers/{id}/versions/{versionId}")
    public Result<Void> deleteVersion(@AuthenticationPrincipal AuthPrincipal principal,
                                      @PathVariable Long id,
                                      @PathVariable Long versionId) {
        enhancementService.deleteVersion(id, versionId, principal.userId(), principal.roleCode());
        return Result.success();
    }
}
