package com.researchos.literature;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.literature.dto.LinkPaperRequest;
import com.researchos.literature.dto.PaperDirectoryItem;
import com.researchos.literature.dto.ProjectPaperItem;
import com.researchos.literature.dto.ProjectPaperUpdateRequest;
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

/**
 * 项目文献中心接口：列表、关联、阅读属性、解除关联。
 */
@Tag(name = "文献中心")
@RestController
@RequestMapping("/api/v1")
public class ProjectPaperController {

    private final ProjectPaperService projectPaperService;

    public ProjectPaperController(ProjectPaperService projectPaperService) {
        this.projectPaperService = projectPaperService;
    }

    @Operation(summary = "项目文献列表")
    @WebLog
    @GetMapping("/projects/{projectId}/papers")
    public Result<PageResult<ProjectPaperItem>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @PathVariable Long projectId,
                                                     @RequestParam(required = false) String keyword,
                                                     @RequestParam(required = false) String readingStatus,
                                                     @RequestParam(required = false) Boolean favorite,
                                                     @RequestParam(defaultValue = "1") int pageNum,
                                                     @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(projectPaperService.listByProject(projectId, principal.userId(),
                principal.roleCode(), keyword, readingStatus, favorite, pageNum, pageSize));
    }

    @Operation(summary = "当前文件夹下无全文的仅元数据文献")
    @WebLog
    @GetMapping("/projects/{projectId}/papers/metadata-only")
    public Result<java.util.List<ProjectPaperItem>> metadataOnly(@AuthenticationPrincipal AuthPrincipal principal,
                                                                 @PathVariable Long projectId,
                                                                 @RequestParam(required = false) Long folderId) {
        return Result.success(projectPaperService.listMetadataOnlyByFolder(projectId, principal.userId(),
                principal.roleCode(), folderId));
    }

    @Operation(summary = "项目论文目录树（核心论文 / 关联文献引用论文）")
    @WebLog
    @GetMapping("/projects/{projectId}/papers/directory")
    public Result<java.util.List<PaperDirectoryItem>> directory(@AuthenticationPrincipal AuthPrincipal principal,
                                                                @PathVariable Long projectId) {
        return Result.success(projectPaperService.listPaperDirectory(projectId, principal.userId(),
                principal.roleCode()));
    }

    @Operation(summary = "关联已有文献到项目")
    @WebLog
    @PostMapping("/projects/{projectId}/papers")
    public Result<ProjectPaperItem> link(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long projectId,
                                         @Valid @RequestBody LinkPaperRequest request) {
        return Result.success(projectPaperService.link(projectId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "更新阅读状态、标签、收藏、进度")
    @WebLog
    @PutMapping("/projects/{projectId}/papers/{paperId}")
    public Result<ProjectPaperItem> updateLink(@AuthenticationPrincipal AuthPrincipal principal,
                                               @PathVariable Long projectId,
                                               @PathVariable Long paperId,
                                               @Valid @RequestBody ProjectPaperUpdateRequest request) {
        return Result.success(projectPaperService.updateLink(projectId, paperId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "解除项目与文献的关联（不删除文献本体）")
    @WebLog
    @DeleteMapping("/projects/{projectId}/papers/{paperId}")
    public Result<Void> unlink(@AuthenticationPrincipal AuthPrincipal principal,
                               @PathVariable Long projectId,
                               @PathVariable Long paperId) {
        projectPaperService.unlink(projectId, paperId, principal.userId(), principal.roleCode());
        return Result.success();
    }
}
