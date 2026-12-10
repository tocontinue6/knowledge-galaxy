package com.researchos.file;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.file.dto.FileResponse;
import com.researchos.file.dto.FileUploadResponse;
import com.researchos.file.dto.MoveFileRequest;
import com.researchos.task.TaskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * 文件接口：上传、列表、详情、下载、删除、移动、重试。
 */
@Tag(name = "文件")
@RestController
@RequestMapping("/api/v1")
public class FileController {

    private final FileService fileService;
    private final TaskService taskService;

    public FileController(FileService fileService, TaskService taskService) {
        this.fileService = fileService;
        this.taskService = taskService;
    }

    @Operation(summary = "上传文件（PDF / DOCX）")
    @WebLog
    @PostMapping(value = "/projects/{projectId}/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<FileUploadResponse> upload(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable Long projectId,
                                             @RequestPart("file") MultipartFile file,
                                             @RequestParam(required = false) Long folderId) {
        return Result.success(fileService.upload(projectId, principal.userId(), principal.roleCode(),
                file, folderId));
    }

    @Operation(summary = "分页查询项目文件")
    @WebLog
    @GetMapping("/projects/{projectId}/files")
    public Result<PageResult<FileResponse>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long projectId,
                                                 @RequestParam(required = false) Long folderId,
                                                 @RequestParam(required = false) String keyword,
                                                 @RequestParam(defaultValue = "1") int pageNum,
                                                 @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(fileService.list(projectId, principal.userId(), principal.roleCode(),
                folderId, keyword, pageNum, pageSize));
    }

    @Operation(summary = "文件详情")
    @WebLog
    @GetMapping("/files/{id}")
    public Result<FileResponse> get(@AuthenticationPrincipal AuthPrincipal principal,
                                    @PathVariable Long id) {
        return Result.success(fileService.get(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "下载文件")
    @WebLog
    @GetMapping("/files/{id}/download")
    public ResponseEntity<Resource> download(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable Long id) {
        FileResponse meta = fileService.get(id, principal.userId(), principal.roleCode());
        Path path = fileService.downloadPath(id, principal.userId(), principal.roleCode());
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(meta.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(MediaType.APPLICATION_PDF)
                .body(new FileSystemResource(path));
    }

    @Operation(summary = "删除文件")
    @WebLog
    @DeleteMapping("/files/{id}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal,
                               @PathVariable Long id) {
        fileService.delete(id, principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "移动文件到指定目录")
    @WebLog
    @PostMapping("/files/{id}/move")
    public Result<FileResponse> move(@AuthenticationPrincipal AuthPrincipal principal,
                                     @PathVariable Long id,
                                     @Valid @RequestBody MoveFileRequest request) {
        return Result.success(fileService.move(id, request.folderId(), principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "重试解析")
    @WebLog
    @PostMapping("/files/{id}/retry")
    public Result<?> retry(@AuthenticationPrincipal AuthPrincipal principal,
                           @PathVariable Long id) {
        return Result.success(taskService.toResponse(fileService.retry(id, principal.userId(),
                principal.roleCode())));
    }

    @Operation(summary = "重新解析（忽略历史任务状态）")
    @WebLog
    @PostMapping("/files/{id}/reparse")
    public Result<?> reparse(@AuthenticationPrincipal AuthPrincipal principal,
                             @PathVariable Long id) {
        return Result.success(taskService.toResponse(fileService.reparse(id, principal.userId(),
                principal.roleCode())));
    }
}
