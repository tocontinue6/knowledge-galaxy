package com.researchos.glossary.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 术语响应：来源文献只回 id 与标题，不含项目内其他信息。
 */
public record GlossaryResponse(
        Long id,
        Long projectId,
        String term,
        List<String> aliases,
        String definition,
        String domain,
        String status,
        Long sourcePaperId,
        String sourcePaperTitle,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
