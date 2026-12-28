package com.researchos.agent.answer;

import com.researchos.agent.dto.ClaimView;
import com.researchos.citation.CitationService.ModelCitation;
import com.researchos.common.util.JsonUtils;
import com.researchos.retrieval.dto.RetrievalItem;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 回答解析（只做容错解析与 DTO 转换，不做裁决）：
 * 1) 解析 answer / claims / citations；
 * 2) 引用 chunkId 为空时按 quote 逐字匹配本次召回分块回填；找不到不匹配原文时不再回填（交由服务端丢弃）；
 * 3) 断言类型与引用有效性、FACT 降级等统一由 {@link AnswerValidator} 裁决。
 * 解析失败返回 null，由调用方退化为纯文本，不影响主链路。
 */
@Component
public class AnswerParser {

    private static final int MAX_CLAIMS = 12;

    public AnswerPayload parse(String raw, List<RetrievalItem> retrievalItems, int promptChars) {
        if (raw == null) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        Map<?, ?> parsed;
        try {
            parsed = JsonUtils.fromJson(raw.substring(start, end + 1), Map.class);
        } catch (RuntimeException ex) {
            return null;
        }
        if (parsed == null || parsed.get("answer") == null) {
            return null;
        }
        String answer = String.valueOf(parsed.get("answer")).trim();
        if (answer.isEmpty()) {
            return null;
        }
        List<ModelCitation> citations = parseCitations(parsed.get("citations"), retrievalItems);
        List<ClaimView> claims = parseClaims(parsed.get("claims"));
        return new AnswerPayload(answer, claims, citations, promptChars);
    }

    private List<ModelCitation> parseCitations(Object node, List<RetrievalItem> retrievalItems) {
        List<ModelCitation> citations = new ArrayList<>();
        if (!(node instanceof List<?> list)) {
            return citations;
        }
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> map)) {
                continue;
            }
            String quote = map.get("quote") == null ? "" : String.valueOf(map.get("quote"));
            Long chunkId = toLong(map.get("chunkId"));
            Long relationId = toLong(map.get("relationId"));
            if (chunkId == null && relationId == null) {
                // 模型被要求输出 chunkId=null，由服务端按引文逐字匹配本次召回分块回填
                chunkId = resolveChunkId(map, quote, retrievalItems);
            }
            if (chunkId == null && relationId == null) {
                continue;
            }
            // 分块引用优先：同时给出 chunkId 与 relationId 时按原文引用处理
            citations.add(new ModelCitation(chunkId, chunkId == null ? relationId : null, quote));
        }
        return citations;
    }

    private List<ClaimView> parseClaims(Object node) {
        if (!(node instanceof List<?> list)) {
            return List.of();
        }
        List<ClaimView> claims = new ArrayList<>();
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> map)) {
                continue;
            }
            String text = stringValue(map.get("text"));
            if (text == null) {
                continue;
            }
            String kind = normalizeKind(map.get("kind"));
            List<Integer> refs = toIntList(map.get("evidenceRefs"));
            claims.add(new ClaimView(text, kind, refs, false));
            if (claims.size() >= MAX_CLAIMS) {
                break;
            }
        }
        return claims;
    }

    /**
     * 引用分块回填：quote 必须能在本次召回分块原文中逐字匹配（确定性规范化后包含）；
     * 仅 paperId/页码一致而 quote 不匹配时不再回填（旧的不可靠 fallback 已移除）。
     */
    private Long resolveChunkId(Map<?, ?> node, String quote, List<RetrievalItem> retrievalItems) {
        if (retrievalItems == null || retrievalItems.isEmpty()) {
            return null;
        }
        String normalizedQuote = QuoteNormalizer.normalize(quote);
        if (normalizedQuote.isEmpty()) {
            return null;
        }
        Long paperId = toLong(node.get("paperId"));
        Integer pageNumber = toInt(node.get("pageNumber"));
        Long samePaperMatch = null;
        for (RetrievalItem item : retrievalItems) {
            if (!"CHUNK".equals(item.type()) || item.chunkId() == null) {
                continue;
            }
            if (paperId != null && item.paperId() != null && !paperId.equals(item.paperId())) {
                continue;
            }
            if (!QuoteNormalizer.normalize(item.text()).contains(normalizedQuote)) {
                continue;
            }
            if (pageNumber != null && pageNumber.equals(item.pageNumber())) {
                return item.chunkId();
            }
            if (samePaperMatch == null) {
                samePaperMatch = item.chunkId();
            }
        }
        return samePaperMatch;
    }

    private String normalizeKind(Object value) {
        String kind = value == null ? "" : String.valueOf(value).trim().toUpperCase(Locale.ROOT);
        return switch (kind) {
            case "FACT", "SYNTHESIS", "INFERENCE", "HYPOTHESIS" -> kind;
            default -> "SYNTHESIS";
        };
    }

    private List<Integer> toIntList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<Integer> result = new ArrayList<>();
        for (Object element : list) {
            Integer number = toInt(element);
            if (number != null && number > 0) {
                result.add(number);
            }
        }
        return result;
    }

    private Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Integer toInt(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }
}
