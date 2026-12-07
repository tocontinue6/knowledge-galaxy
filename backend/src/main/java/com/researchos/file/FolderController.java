package com.researchos.file;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.file.dto.FolderCreateRequest;
import com.researchos.file.dto.FolderResponse;
import com.researchos.file.dto.FolderUpdateRequest;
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
 * 文件夹接口：扁平列表由前端组树。
 */
@Tag(name = "文件夹")
@RestController
@RequestMapping("/api/v1")
public class FolderController {

    private final FolderService folderService;

    public FolderController(FolderService folderService) {
        this.folderService = folderService;
    }

    @Operation(summary = "查询项目全部文件夹（扁平）")
    @WebLog
    @GetMapping("/projects/{projectId}/folders")
    public Result<List<FolderResponse>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable Long projectId) {
        return Result.success(folderService.list(projectId, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "创建文件夹")
    @WebLog
    @PostMapping("/projects/{projectId}/folders")
    public Result<FolderResponse> create(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long projectId,
                                         @Valid @RequestBody FolderCreateRequest request) {
        return Result.success(folderService.create(projectId, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "重命名或移动文件夹")
    @WebLog
    @PutMapping("/folders/{id}")
    public Result<FolderResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long id,
                                         @Valid @RequestBody FolderUpdateRequest request) {
        return Result.success(folderService.update(id, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "删除文件夹（仅空目录）")
    @WebLog
    @DeleteMapping("/folders/{id}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal,
                               @PathVariable Long id) {
        folderService.delete(id, principal.userId(), principal.roleCode());
        return Result.success();
    }
}
