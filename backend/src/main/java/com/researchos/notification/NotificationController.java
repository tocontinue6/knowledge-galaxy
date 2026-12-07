package com.researchos.notification;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.notification.dto.NotificationResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 站内通知接口：只操作当前登录用户自己的通知。
 */
@Tag(name = "站内通知")
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @Operation(summary = "我的通知列表")
    @WebLog
    @GetMapping
    public Result<PageResult<NotificationResponse>> list(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(notificationService.list(principal.userId(), unreadOnly, pageNum, pageSize));
    }

    @Operation(summary = "未读通知数量")
    @WebLog
    @GetMapping("/unread-count")
    public Result<Long> unreadCount(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(notificationService.unreadCount(principal.userId()));
    }

    @Operation(summary = "标记单条已读")
    @WebLog
    @PostMapping("/{id}/read")
    public Result<Void> markRead(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        notificationService.markRead(id, principal.userId());
        return Result.success();
    }

    @Operation(summary = "全部标记已读")
    @WebLog
    @PostMapping("/read-all")
    public Result<Integer> markAllRead(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(notificationService.markAllRead(principal.userId()));
    }

    @Operation(summary = "删除通知")
    @WebLog
    @DeleteMapping("/{id}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        notificationService.delete(id, principal.userId());
        return Result.success();
    }
}
