package com.researchos.glossary;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.glossary.dto.GlossaryCorrectionRequest;
import com.researchos.glossary.dto.GlossaryRequest;
import com.researchos.glossary.dto.GlossaryResponse;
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
 * 项目术语表接口：项目内 CRUD 与重述结果的人工纠正。
 * 所有接口都经 ProjectAccessGuard 校验项目归属，越权返回 40300。
 */
@Tag(name = "项目术语表")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/glossary")
public class GlossaryController {

    private final GlossaryService service;

    public GlossaryController(GlossaryService service) {
        this.service = service;
    }

    @Operation(summary = "术语列表（可按关键词与状态筛选）")
    @WebLog
    @GetMapping
    public Result<List<GlossaryResponse>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                               @PathVariable Long projectId,
                                               @RequestParam(required = false) String keyword,
                                               @RequestParam(required = false) String status) {
        return Result.success(service.list(projectId, principal.userId(), principal.roleCode(),
                keyword, status));
    }

    @Operation(summary = "新增术语（同项目归一后判重，重复返回 42200）")
    @WebLog
    @PostMapping
    public Result<GlossaryResponse> create(@AuthenticationPrincipal AuthPrincipal principal,
                                           @PathVariable Long projectId,
                                           @Valid @RequestBody GlossaryRequest request) {
        return Result.success(service.create(projectId, principal.userId(), principal.roleCode(),
                request));
    }

    @Operation(summary = "编辑术语")
    @WebLog
    @PutMapping("/{id}")
    public Result<GlossaryResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
                                           @PathVariable Long projectId,
                                           @PathVariable Long id,
                                           @Valid @RequestBody GlossaryRequest request) {
        return Result.success(service.update(projectId, id, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "删除术语（软删除）")
    @WebLog
    @DeleteMapping("/{id}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal,
                               @PathVariable Long projectId,
                               @PathVariable Long id) {
        service.delete(projectId, id, principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "人工纠正重述结果并回写术语表")
    @WebLog
    @PostMapping("/{id}/corrections")
    public Result<GlossaryResponse> correct(@AuthenticationPrincipal AuthPrincipal principal,
                                            @PathVariable Long projectId,
                                            @PathVariable Long id,
                                            @Valid @RequestBody GlossaryCorrectionRequest request) {
        return Result.success(service.correct(projectId, id, principal.userId(),
                principal.roleCode(), request));
    }
}
