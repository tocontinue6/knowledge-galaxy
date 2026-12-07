package com.researchos.admin.dto;

/**
 * 管理端用户查询条件。keyword 同时匹配昵称与邮箱，其余条件为空表示不过滤。
 */
public record AdminUserQuery(
        String keyword,
        String status,
        String role,
        Boolean mentorVerified,
        Integer pageNum,
        Integer pageSize
) {
}
