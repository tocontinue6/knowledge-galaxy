package com.researchos.glossary.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 术语新增/更新请求。status 为空时新增默认 CANDIDATE、更新保持原状态。
 */
public record GlossaryRequest(
        @NotBlank(message = "术语不能为空")
        @Size(max = 128, message = "术语不能超过 128 字")
        String term,

        @Size(max = 10, message = "别名最多 10 个")
        List<@Size(max = 128, message = "单个别名不能超过 128 字") String> aliases,

        @Size(max = 2000, message = "释义不能超过 2000 字")
        String definition,

        @Size(max = 64, message = "领域不能超过 64 字")
        String domain,

        String status,
        Long sourcePaperId
) {
}
