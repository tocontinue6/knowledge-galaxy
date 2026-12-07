package com.researchos.user;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.user.dto.UserDirectoryItem;
import com.researchos.user.mapper.SysUserMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户目录：用于定向分享时选择接收人，只返回最小可见信息。
 */
@Tag(name = "用户目录")
@RestController
@RequestMapping("/api/v1/users")
public class UserDirectoryController {

    private static final int LIMIT = 10;

    private final SysUserMapper userMapper;

    public UserDirectoryController(SysUserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Operation(summary = "按昵称或邮箱搜索用户")
    @WebLog
    @GetMapping("/search")
    public Result<List<UserDirectoryItem>> search(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @RequestParam String keyword) {
        String trimmed = keyword == null ? "" : keyword.trim();
        if (trimmed.isEmpty()) {
            return Result.success(List.of());
        }
        List<UserDirectoryItem> items = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getDeleted, 0L)
                        .eq(SysUser::getStatus, "ACTIVE")
                        .ne(SysUser::getId, principal.userId())
                        .and(w -> w.like(SysUser::getDisplayName, trimmed)
                                .or().like(SysUser::getEmail, trimmed))
                        .orderByAsc(SysUser::getId)
                        .last("LIMIT " + LIMIT))
                .stream()
                .map(user -> new UserDirectoryItem(user.getId(), user.getDisplayName(), user.getEmail(),
                        user.getMentorVerified() != null && user.getMentorVerified() == 1,
                        user.getResearchField()))
                .toList();
        return Result.success(items);
    }
}
