package com.researchos.share;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.graph.dto.KnowledgeRelationCreateRequest;
import com.researchos.share.dto.ShareCreateRequest;
import com.researchos.share.dto.ShareResponse;
import com.researchos.share.dto.ShareUpdateRequest;
import com.researchos.share.dto.SharedGraphResponse;
import com.researchos.share.dto.SharedNodeRequest;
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
 * 定向分享接口：资源所有者把快照分享给指定用户，接收方按分享权限查看或编辑知识图谱。
 * 归属与可见性校验全部在 ShareService 内完成。
 */
@Tag(name = "定向分享")
@RestController
@RequestMapping("/api/v1/shares")
public class ShareController {

    private final ShareService shareService;

    public ShareController(ShareService shareService) {
        this.shareService = shareService;
    }

    @Operation(summary = "创建定向分享并通知接收人")
    @WebLog
    @PostMapping
    public Result<ShareResponse> create(@AuthenticationPrincipal AuthPrincipal principal,
                                        @Valid @RequestBody ShareCreateRequest request) {
        return Result.success(shareService.create(principal.userId(), request));
    }

    @Operation(summary = "我发出的分享")
    @WebLog
    @GetMapping("/mine")
    public Result<PageResult<ShareResponse>> mine(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "12") int pageSize) {
        return Result.success(shareService.mine(principal.userId(), pageNum, pageSize));
    }

    @Operation(summary = "分享给我的资源")
    @WebLog
    @GetMapping("/received")
    public Result<PageResult<ShareResponse>> received(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "12") int pageSize) {
        return Result.success(shareService.received(principal.userId(), pageNum, pageSize));
    }

    @Operation(summary = "撤销分享（仅发起人）")
    @WebLog
    @DeleteMapping("/{id}")
    public Result<Void> revoke(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        shareService.revoke(id, principal.userId());
        return Result.success();
    }

    @Operation(summary = "调整分享权限与有效期（仅发起人）")
    @WebLog
    @PutMapping("/{id}")
    public Result<ShareResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
                                        @PathVariable Long id,
                                        @RequestBody ShareUpdateRequest request) {
        return Result.success(shareService.update(id, principal.userId(), request));
    }

    @Operation(summary = "打开共享知识图谱（VIEW 只读 / EDIT 可编辑）")
    @WebLog
    @GetMapping("/{id}/graph")
    public Result<SharedGraphResponse> graph(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable Long id) {
        return Result.success(shareService.sharedGraph(id, principal.userId()));
    }

    @Operation(summary = "共享图谱新增知识节点（需 EDIT 权限）")
    @WebLog
    @PostMapping("/{id}/graph/nodes")
    public Result<SharedGraphResponse> createNode(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long id,
                                                  @Valid @RequestBody SharedNodeRequest request) {
        return Result.success(shareService.createNode(id, principal.userId(), request));
    }

    @Operation(summary = "共享图谱编辑知识节点（需 EDIT 权限）")
    @WebLog
    @PutMapping("/{id}/graph/nodes/{nodeId}")
    public Result<SharedGraphResponse> updateNode(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long id, @PathVariable Long nodeId,
                                                  @Valid @RequestBody SharedNodeRequest request) {
        return Result.success(shareService.updateNode(id, principal.userId(), nodeId, request));
    }

    @Operation(summary = "共享图谱删除知识节点（需 EDIT 权限）")
    @WebLog
    @DeleteMapping("/{id}/graph/nodes/{nodeId}")
    public Result<SharedGraphResponse> deleteNode(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long id, @PathVariable Long nodeId) {
        return Result.success(shareService.deleteNode(id, principal.userId(), nodeId));
    }

    @Operation(summary = "共享图谱新增关系（需 EDIT 权限）")
    @WebLog
    @PostMapping("/{id}/graph/relations")
    public Result<SharedGraphResponse> createRelation(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id,
            @Valid @RequestBody KnowledgeRelationCreateRequest request) {
        return Result.success(shareService.createRelation(id, principal.userId(), request));
    }

    @Operation(summary = "共享图谱删除关系（需 EDIT 权限）")
    @WebLog
    @DeleteMapping("/{id}/graph/relations/{relationId}")
    public Result<SharedGraphResponse> deleteRelation(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @PathVariable Long id,
                                                      @PathVariable Long relationId) {
        return Result.success(shareService.deleteRelation(id, principal.userId(), relationId));
    }
}
