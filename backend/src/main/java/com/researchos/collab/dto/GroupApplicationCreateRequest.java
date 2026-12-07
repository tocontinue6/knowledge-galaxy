package com.researchos.collab.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 提交加入申请。name 为申请人自填姓名，其余为补充材料。
 */
public record GroupApplicationCreateRequest(
        @NotBlank(message = "姓名不能为空")
        @Size(max = 64, message = "姓名不能超过 64 字")
        String name,

        @Size(max = 128, message = "专业不能超过 128 字")
        String major,
        @Size(max = 64, message = "年级不能超过 64 字")
        String grade,
        String intro,
        String researchExperience,
        @Size(max = 500, message = "研究兴趣不能超过 500 字")
        String interests,
        @Size(max = 500, message = "技能不能超过 500 字")
        String skills,
        @Size(max = 1000, message = "附件地址不能超过 1000 字")
        String attachmentUrl
) {
}
