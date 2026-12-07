package com.researchos.search;

import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.search.dto.PublicAchievementItem;
import com.researchos.search.dto.PublicGroupItem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公开资源接口：仅返回显式公开的成果与小组，登录后即可浏览，不校验项目归属。
 */
@Tag(name = "公开资源")
@RestController
@RequestMapping("/api/v1/public")
public class PublicController {

    private final PublicResourceService publicResourceService;

    public PublicController(PublicResourceService publicResourceService) {
        this.publicResourceService = publicResourceService;
    }

    @Operation(summary = "公开成果列表（仅 public_visible=1）")
    @WebLog
    @GetMapping("/achievements")
    public Result<PageResult<PublicAchievementItem>> achievements(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(publicResourceService.listAchievements(keyword, pageNum, pageSize));
    }

    @Operation(summary = "公开小组列表（仅 PUBLIC + ACTIVE）")
    @WebLog
    @GetMapping("/groups")
    public Result<PageResult<PublicGroupItem>> groups(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(publicResourceService.listGroups(keyword, pageNum, pageSize));
    }
}
