package com.researchos.agent.tool;

import java.util.Map;

/**
 * 工具参数读取：统一处理数字、字符串与范围收敛，避免每个工具重复解析。
 * 工具执行前的类型校验由 ToolPlanValidator 负责，这里只做运行期宽松解析。
 */
public final class ToolArgs {

    private ToolArgs() {
    }

    public static Long longValue(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()
                && text.chars().allMatch(Character::isDigit)) {
            return Long.valueOf(text);
        }
        return null;
    }

    public static String text(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    public static int intValue(Map<String, Object> args, String key, int fallback, int min, int max) {
        Object value = args.get(key);
        Integer parsed = null;
        if (value instanceof Number number) {
            parsed = number.intValue();
        } else if (value instanceof String text && !text.isBlank()) {
            try {
                parsed = Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                parsed = null;
            }
        }
        int result = parsed == null ? fallback : parsed;
        return Math.min(Math.max(result, min), max);
    }
}
