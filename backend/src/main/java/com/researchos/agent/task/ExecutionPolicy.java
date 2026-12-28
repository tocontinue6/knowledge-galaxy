package com.researchos.agent.task;

/**
 * 执行控制策略（服务端计算）：风险等级与是否需要用户确认。
 * 模型输出不包含、也不得影响这两个字段。
 */
public record ExecutionPolicy(String riskLevel, boolean requiresUserConfirmation) {

    public static final ExecutionPolicy READ_ONLY = new ExecutionPolicy("L0", false);
    /** 创建知识草稿/保存笔记等写操作需用户确认（L2） */
    public static final ExecutionPolicy CONFIRMED_WRITE = new ExecutionPolicy("L2", true);
}
