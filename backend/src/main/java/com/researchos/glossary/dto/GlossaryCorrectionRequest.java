package com.researchos.glossary.dto;

import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 人工纠正请求：只覆盖传入的非空字段，纠正后条目固定为已确认，并写入审计。
 */
public record GlossaryCorrectionRequest(
        @Size(max = 128, message = "术语不能超过 128 字")
        String term,

        @Size(max = 10, message = "别名最多 10 个")
        List<@Size(max = 128, message = "单个别名不能超过 128 字") String> aliases,

        @Size(max = 2000, message = "释义不能超过 2000 字")
        String definition,

        @Size(max = 500, message = "纠正说明不能超过 500 字")
        String note
) {
}
