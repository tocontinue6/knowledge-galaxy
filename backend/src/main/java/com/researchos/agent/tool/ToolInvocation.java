package com.researchos.agent.tool;

import java.util.Map;

/**
 * 一次工具调用计划。args 为工具输入（如 paperId）。
 */
public record ToolInvocation(String name, Map<String, Object> args) {
}
