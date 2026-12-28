package com.researchos.agent.answer;

/**
 * 引文规范化（确定性规则，不使用语义相似度兜底）：
 * CRLF/LF 统一、所有 Unicode 空白（含全角空格、不间断空格、BOM）折叠为单个空格、首尾清理。
 * PDF 断行连字符、上下标与公式字符暂不处理，需真实样本正反例校准后再决定是否加入。
 */
final class QuoteNormalizer {

    private QuoteNormalizer() {
    }

    static String normalize(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder(text.length());
        boolean pendingSpace = false;
        for (int index = 0; index < text.length(); index++) {
            char c = text.charAt(index);
            if (isSpace(c)) {
                pendingSpace = builder.length() > 0;
                continue;
            }
            if (pendingSpace) {
                builder.append(' ');
                pendingSpace = false;
            }
            builder.append(c);
        }
        return builder.toString();
    }

    private static boolean isSpace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\uFEFF';
    }
}
