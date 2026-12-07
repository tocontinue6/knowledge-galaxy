package com.researchos.search;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.search.dto.SearchResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 全局搜索接口：一次请求返回多类型分组结果，避免前端为每类资源各发一次请求。
 */
@Tag(name = "全局搜索")
@RestController
@RequestMapping("/api/v1")
public class SearchController {

    private final SearchService searchService;

    public SearchController(SearchService searchService) {
        this.searchService = searchService;
    }

    @Operation(summary = "全局搜索（按类型分组，每类最多 limit 条）")
    @WebLog
    @GetMapping("/search")
    public Result<SearchResponse> search(@AuthenticationPrincipal AuthPrincipal principal,
                                         @RequestParam(required = false) String keyword,
                                         @RequestParam(defaultValue = "5") Integer limit) {
        return Result.success(searchService.search(principal.userId(), principal.roleCode(), keyword, limit));
    }
}
