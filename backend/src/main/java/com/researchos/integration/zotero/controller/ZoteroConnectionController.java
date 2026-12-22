package com.researchos.integration.zotero.controller;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.integration.zotero.dto.ZoteroApiKeyRequest;
import com.researchos.integration.zotero.dto.ZoteroAuthorizeResponse;
import com.researchos.integration.zotero.dto.ZoteroConnectionResponse;
import com.researchos.integration.zotero.dto.ZoteroConnectionsResponse;
import com.researchos.integration.zotero.dto.ZoteroReauthorizeRequest;
import com.researchos.integration.zotero.dto.ZoteroSyncStartResponse;
import com.researchos.integration.zotero.service.ZoteroConnectionService;
import com.researchos.integration.zotero.service.ZoteroSyncService;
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
import org.springframework.web.bind.annotation.RestController;

/**
 * Zotero 文献库授权连接管理：所有接口需登录，按当前用户隔离，响应不包含凭证。
 */
@Tag(name = "Zotero 连接")
@RestController
@RequestMapping("/api/v1/zotero/connections")
public class ZoteroConnectionController {

    private final ZoteroConnectionService connectionService;
    private final ZoteroSyncService syncService;

    public ZoteroConnectionController(ZoteroConnectionService connectionService,
                                      ZoteroSyncService syncService) {
        this.connectionService = connectionService;
        this.syncService = syncService;
    }

    @Operation(summary = "当前用户的 Zotero 连接列表")
    @WebLog
    @GetMapping
    public Result<ZoteroConnectionsResponse> list(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(connectionService.list(principal.userId()));
    }

    @Operation(summary = "发起 Zotero 文献库授权连接")
    @WebLog
    @PostMapping("/authorize")
    public Result<ZoteroAuthorizeResponse> authorize(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestBody(required = false) ZoteroReauthorizeRequest request) {
        Long reconnectId = request == null ? null : request.reconnectId();
        return Result.success(connectionService.authorize(principal.userId(), reconnectId));
    }

    @Operation(summary = "开发/测试期使用手动 API Key 连接（prod 关闭）")
    @WebLog
    @PostMapping("/api-key")
    public Result<ZoteroConnectionResponse> connectWithApiKey(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody ZoteroApiKeyRequest request) {
        return Result.success(connectionService.connectWithApiKey(principal.userId(), request.apiKey()));
    }

    @Operation(summary = "重新授权已有连接")
    @WebLog
    @PostMapping("/{id}/reauthorize")
    public Result<ZoteroAuthorizeResponse> reauthorize(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long id) {
        return Result.success(connectionService.authorize(principal.userId(), id));
    }

    @Operation(summary = "手动触发增量同步（仅刷新已导入条目与批注，不自动导入新增条目）")
    @WebLog
    @PostMapping("/{id}/sync")
    public Result<ZoteroSyncStartResponse> sync(@AuthenticationPrincipal AuthPrincipal principal,
                                                @PathVariable Long id) {
        return Result.success(syncService.start(principal.userId(), id));
    }

    @Operation(summary = "断开 Zotero 连接（不删除已导入数据）")
    @WebLog
    @DeleteMapping("/{id}")
    public Result<Void> revoke(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        connectionService.revoke(principal.userId(), id);
        return Result.success();
    }
}
