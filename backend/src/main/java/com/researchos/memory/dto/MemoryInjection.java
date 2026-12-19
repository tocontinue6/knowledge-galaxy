package com.researchos.memory.dto;

import java.util.List;

/**
 * 记忆注入结果：block 为拼入提示词的记忆块（空串表示无可用记忆），memoryIds 为本次使用的记忆编号。
 * 运行记录只保存 memoryIds，不保存记忆全文。
 */
public record MemoryInjection(String block, List<Long> memoryIds) {

    public static final MemoryInjection EMPTY = new MemoryInjection("", List.of());

    public boolean isEmpty() {
        return block == null || block.isBlank();
    }
}
