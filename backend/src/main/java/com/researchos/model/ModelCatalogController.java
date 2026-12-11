package com.researchos.model;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import com.researchos.model.dto.ModelCatalogRequest;
import com.researchos.model.dto.ModelCatalogResponse;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 平台模型目录接口：用户侧只读启用条目；管理端维护全部条目，写操作审计。
 */
@Tag(name = "平台模型目录")
@RestController
@RequestMapping("/api/v1")
public class ModelCatalogController {

    private final ModelCatalogService service;

    public ModelCatalogController(ModelCatalogService service) {
        this.service = service;
    }

    @Operation(summary = "平台模型目录（启用条目，登录用户可见）")
    @WebLog
    @GetMapping("/ai/model-catalog")
    public Result<List<ModelCatalogResponse>> active(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(service.listActive());
    }

    @Operation(summary = "平台模型目录（ADMIN，含停用）")
    @WebLog
    @GetMapping("/admin/model-catalog")
    public Result<List<ModelCatalogResponse>> all(@AuthenticationPrincipal AuthPrincipal principal) {
        requireAdmin(principal);
        return Result.success(service.listAll());
    }

    @Operation(summary = "新建模型目录条目（ADMIN）")
    @WebLog
    @PostMapping("/admin/model-catalog")
    public Result<ModelCatalogResponse> create(@AuthenticationPrincipal AuthPrincipal principal,
                                               @Valid @RequestBody ModelCatalogRequest request) {
        requireAdmin(principal);
        return Result.success(service.create(principal.userId(), request));
    }

    @Operation(summary = "编辑模型目录条目（ADMIN）")
    @WebLog
    @PutMapping("/admin/model-catalog/{id}")
    public Result<ModelCatalogResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
                                               @PathVariable Long id,
                                               @Valid @RequestBody ModelCatalogRequest request) {
        requireAdmin(principal);
        return Result.success(service.update(principal.userId(), id, request));
    }

    @Operation(summary = "删除模型目录条目（ADMIN，软删除）")
    @WebLog
    @DeleteMapping("/admin/model-catalog/{id}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal,
                               @PathVariable Long id) {
        requireAdmin(principal);
        service.delete(principal.userId(), id);
        return Result.success();
    }

    private void requireAdmin(AuthPrincipal principal) {
        if (!"ADMIN".equals(principal.roleCode())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅管理员可维护平台模型目录");
        }
    }
}
