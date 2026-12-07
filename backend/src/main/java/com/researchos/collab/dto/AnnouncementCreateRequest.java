package com.researchos.collab.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 发布小组公告，仅导师/管理员可用。
 */
public record AnnouncementCreateRequest(
        @NotBlank(message = "公告标题不能为空")
        @Size(max = 255, message = "公告标题不能超过 255 字")
        String title,

        @NotBlank(message = "公告内容不能为空")
        String content,

        Boolean pinned
) {
}
