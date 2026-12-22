package com.researchos.integration.zotero.controller;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.integration.zotero.dto.ZoteroCollectionResponse;
import com.researchos.integration.zotero.dto.ZoteroItemDetailResponse;
import com.researchos.integration.zotero.dto.ZoteroItemPageResponse;
import com.researchos.integration.zotero.dto.ZoteroLibrariesResponse;
import com.researchos.integration.zotero.service.ZoteroLibraryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Zotero 文献库只读浏览接口：所有接口需登录并按当前用户连接隔离，不返回任何凭证。
 */
@Tag(name = "Zotero 文献库")
@RestController
@RequestMapping("/api/v1/zotero")
public class ZoteroLibraryController {

    private final ZoteroLibraryService libraryService;

    public ZoteroLibraryController(ZoteroLibraryService libraryService) {
        this.libraryService = libraryService;
    }

    @Operation(summary = "当前连接可访问的文献库（个人 + 群组）")
    @WebLog
    @GetMapping("/library")
    public Result<ZoteroLibrariesResponse> libraries(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @RequestParam Long integrationId) {
        return Result.success(libraryService.libraries(principal.userId(), integrationId));
    }

    @Operation(summary = "指定文献库的 Collection 列表")
    @WebLog
    @GetMapping("/collections")
    public Result<List<ZoteroCollectionResponse>> collections(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam Long integrationId,
            @RequestParam String libraryType,
            @RequestParam String libraryId) {
        return Result.success(libraryService.collections(principal.userId(), integrationId,
                libraryType, libraryId));
    }

    @Operation(summary = "条目分页浏览（可按 Collection 过滤）")
    @WebLog
    @GetMapping("/items")
    public Result<ZoteroItemPageResponse> items(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam Long integrationId,
            @RequestParam String libraryType,
            @RequestParam String libraryId,
            @RequestParam(required = false) String collectionKey,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        return Result.success(libraryService.items(principal.userId(), integrationId,
                libraryType, libraryId, collectionKey, page, pageSize));
    }

    @Operation(summary = "条目详情（含附件与批注摘要）")
    @WebLog
    @GetMapping("/items/{itemKey}")
    public Result<ZoteroItemDetailResponse> item(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam Long integrationId,
            @RequestParam String libraryType,
            @RequestParam String libraryId,
            @PathVariable String itemKey) {
        return Result.success(libraryService.item(principal.userId(), integrationId,
                libraryType, libraryId, itemKey));
    }
}
