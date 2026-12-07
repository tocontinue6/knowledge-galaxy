package com.researchos.model;

/**
 * 文本生成抽象。业务模块只依赖本接口，禁止出现厂商名与模型名常量。
 */
public interface ModelClient {

    /**
     * 一次性生成（非流式）。流式能力在切片 9 通过 SSE 单独封装。
     */
    String complete(String systemPrompt, String userPrompt);
}
