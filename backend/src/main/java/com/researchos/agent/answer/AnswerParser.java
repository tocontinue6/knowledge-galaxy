package com.researchos.agent.answer;

import com.researchos.agent.dto.ClaimView;
import com.researchos.agent.evidence.EvidenceBundle;
import com.researchos.agent.evidence.EvidenceItem;
import com.researchos.citation.CitationService.ModelCitation;
import com.researchos.common.util.JsonUtils;
import com.researchos.retrieval.dto.RetrievalItem;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 回答解析：容错提取 answer / claims / citations，并做两项服务端校验：
 * 1) FACT 断言必须至少指向一个原文分块，否则降级为 SYNTHESIS；
 * 2) 引用只接受本次召回的分块，模型未给 chunkId 时按 paperId/页码/引文回填。
 * 解析失败返回 null，由调用方退化为纯文本，不影响主链路。
 */
@Component
public class AnswerParser {

    private static final int MAX_CLAIMS = 12;

    public AnswerPayload parse(String raw, EvidenceBundle bundle,
                               List<RetrievalItem> retrievalItems, int promptChars) {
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
        List<ClaimView> claims = parseClaims(parsed.get("claims"), bundle);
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
                // 新提示词要求模型输出 chunkId=null，由服务端按 paperId/页码/引文回填真实分块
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

    private List<ClaimView> parseClaims(Object node, EvidenceBundle bundle) {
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
            boolean downgraded = false;
            if ("FACT".equals(kind) && !hasChunkRef(refs, bundle)) {
                kind = "SYNTHESIS";
                downgraded = true;
            }
            claims.add(new ClaimView(text, kind, refs, downgraded));
            if (claims.size() >= MAX_CLAIMS) {
                break;
            }
        }
        return claims;
    }

    private boolean hasChunkRef(List<Integer> refs, EvidenceBundle bundle) {
        if (bundle == null || refs.isEmpty()) {
            return false;
        }
        return refs.stream().anyMatch(ref -> bundle.kindOf(ref) == EvidenceItem.Kind.CHUNK);
    }

    private String normalizeKind(Object value) {
        String kind = value == null ? "" : String.valueOf(value).trim().toUpperCase(Locale.ROOT);
        return switch (kind) {
            case "FACT", "SYNTHESIS", "INFERENCE" -> kind;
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

    private Long resolveChunkId(Map<?, ?> node, String quote, List<RetrievalItem> retrievalItems) {
        if (retrievalItems == null || retrievalItems.isEmpty()) {
            return null;
        }
        Long paperId = toLong(node.get("paperId"));
        Integer pageNumber = toInt(node.get("pageNumber"));
        String normalizedQuote = normalizeText(quote);
        Long fallback = null;
        for (RetrievalItem item : retrievalItems) {
            if (!"CHUNK".equals(item.type()) || item.chunkId() == null) {
                continue;
            }
            if (paperId != null && item.paperId() != null && !paperId.equals(item.paperId())) {
                continue;
            }
            if (pageNumber != null && item.pageNumber() != null && !pageNumber.equals(item.pageNumber())) {
                continue;
            }
            if (!normalizedQuote.isEmpty() && normalizeText(item.text()).contains(normalizedQuote)) {
                return item.chunkId();
            }
            if (fallback == null) {
                fallback = item.chunkId();
            }
        }
        return fallback;
    }

    private String normalizeText(String text) {
        return text == null ? "" : text.replaceAll("\\s+", " ").trim();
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
