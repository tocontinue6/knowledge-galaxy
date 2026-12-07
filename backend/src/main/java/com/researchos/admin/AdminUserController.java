package com.researchos.admin;

import com.researchos.admin.dto.AdminUserBatchDeleteRequest;
import com.researchos.admin.dto.AdminUserBatchResult;
import com.researchos.admin.dto.AdminUserBatchRoleRequest;
import com.researchos.admin.dto.AdminUserBatchStatusRequest;
import com.researchos.admin.dto.AdminUserItem;
import com.researchos.admin.dto.AdminUserQuery;
import com.researchos.admin.dto.AdminUserStats;
import com.researchos.admin.dto.ResetPasswordResponse;
import com.researchos.admin.dto.UserMentorUpdateRequest;
import com.researchos.admin.dto.UserStatusUpdateRequest;
import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端用户管理接口。仅 ADMIN 可访问，所有写操作写审计。
 */
@Tag(name = "用户管理")
@RestController
@RequestMapping("/api/v1/admin")
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @Operation(summary = "用户列表（ADMIN）")
    @WebLog
    @GetMapping("/users")
    public Result<PageResult<AdminUserItem>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @RequestParam(required = false) String keyword,
                                                  @RequestParam(required = false) String status,
                                                  @RequestParam(required = false) String role,
                                                  @RequestParam(required = false) Boolean mentorVerified,
                                                  @RequestParam(defaultValue = "1") int pageNum,
                                                  @RequestParam(defaultValue = "20") int pageSize) {
        requireAdmin(principal);
        return Result.success(adminUserService.list(
                new AdminUserQuery(keyword, status, role, mentorVerified, pageNum, pageSize)));
    }

    @Operation(summary = "用户统计（ADMIN）")
    @WebLog
    @GetMapping("/users/stats")
    public Result<AdminUserStats> stats(@AuthenticationPrincipal AuthPrincipal principal) {
        requireAdmin(principal);
        return Result.success(adminUserService.stats());
    }

    @Operation(summary = "启用/禁用账号（ADMIN）")
    @PutMapping("/users/{id}/status")
    public Result<AdminUserItem> updateStatus(@AuthenticationPrincipal AuthPrincipal principal,
                                              @PathVariable Long id,
                                              @Valid @RequestBody UserStatusUpdateRequest request) {
        requireAdmin(principal);
        return Result.success(adminUserService.updateStatus(principal.userId(), id, request.status()));
    }

    @Operation(summary = "设置导师认证标记（ADMIN）")
    @PutMapping("/users/{id}/mentor")
    public Result<AdminUserItem> updateMentor(@AuthenticationPrincipal AuthPrincipal principal,
                                              @PathVariable Long id,
                                              @Valid @RequestBody UserMentorUpdateRequest request) {
        requireAdmin(principal);
        return Result.success(adminUserService.updateMentor(principal.userId(), id,
                request.mentorVerified()));
    }

    @Operation(summary = "重置用户密码（ADMIN，返回一次性临时密码）")
    @PostMapping("/users/{id}/reset-password")
    public Result<ResetPasswordResponse> resetPassword(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long id) {
        requireAdmin(principal);
        return Result.success(adminUserService.resetPassword(principal.userId(), id));
    }

    @Operation(summary = "批量启用/禁用账号（ADMIN，当前管理员自动跳过）")
    @WebLog
    @PostMapping("/users/batch/status")
    public Result<AdminUserBatchResult> batchStatus(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @Valid @RequestBody AdminUserBatchStatusRequest request) {
        requireAdmin(principal);
        return Result.success(adminUserService.batchUpdateStatus(principal.userId(),
                request.userIds(), request.status()));
    }

    @Operation(summary = "批量调整角色（ADMIN，当前管理员自动跳过）")
    @WebLog
    @PostMapping("/users/batch/role")
    public Result<AdminUserBatchResult> batchRole(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @Valid @RequestBody AdminUserBatchRoleRequest request) {
        requireAdmin(principal);
        return Result.success(adminUserService.batchUpdateRole(principal.userId(),
                request.userIds(), request.roleCode()));
    }

    @Operation(summary = "批量注销账号（ADMIN，当前管理员自动跳过）")
    @WebLog
    @PostMapping("/users/batch/delete")
    public Result<AdminUserBatchResult> batchDelete(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @Valid @RequestBody AdminUserBatchDeleteRequest request) {
        requireAdmin(principal);
        return Result.success(adminUserService.batchDelete(principal.userId(), request.userIds()));
    }

    private void requireAdmin(AuthPrincipal principal) {
        if (!"ADMIN".equals(principal.roleCode())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅管理员可管理用户");
        }
    }
}
