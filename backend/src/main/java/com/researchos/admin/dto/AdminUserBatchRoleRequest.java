package com.researchos.admin.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 批量调整角色。单次最多 100 个，当前登录管理员会被跳过。
 */
public record AdminUserBatchRoleRequest(
        @NotEmpty(message = "请选择要操作的账号")
        @Size(max = 100, message = "单次最多操作 100 个账号")
        List<Long> userIds,

        String roleCode
) {
}
