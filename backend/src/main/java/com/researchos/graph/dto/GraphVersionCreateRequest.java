package com.researchos.graph.dto;

import jakarta.validation.constraints.Size;

/**
 * 创建图谱版本，changeNote 记录修改原因。
 */
public record GraphVersionCreateRequest(
        @Size(max = 500, message = "版本说明不能超过 500 字")
        String changeNote
) {
}
