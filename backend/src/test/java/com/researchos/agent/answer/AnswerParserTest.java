package com.researchos.agent.answer;

import com.researchos.agent.dto.ClaimView;
import com.researchos.agent.evidence.EvidenceBundle;
import com.researchos.agent.evidence.EvidenceItem;
import com.researchos.retrieval.dto.RetrievalItem;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 回答解析：断言降级、引用回填与非法 JSON 容错。
 */
class AnswerParserTest {

    private final AnswerParser parser = new AnswerParser();
    private final EvidenceBundle bundle = new EvidenceBundle(
            List.of(new EvidenceItem(EvidenceItem.Kind.CHUNK, 9L, 3L, 9L, null, null, 5,
                            null, "原文", 0.8, Map.of()),
                    new EvidenceItem(EvidenceItem.Kind.KNOWLEDGE, 12L, null, null, 12L, null,
                            null, "知识", "内容", 0.7, Map.of())),
            Map.of("chunk", 1, "knowledge", 1),
            Map.of(1, EvidenceItem.Kind.CHUNK, 2, EvidenceItem.Kind.KNOWLEDGE),
            false, false, false, List.of(), "ctx");

    @Test
    void factWithoutChunkRefShouldBeDowngraded() {
        String raw = "{\"answer\":\"答案\",\"claims\":["
                + "{\"text\":\"结论一\",\"kind\":\"FACT\",\"evidenceRefs\":[2]},"
                + "{\"text\":\"结论二\",\"kind\":\"FACT\",\"evidenceRefs\":[1]}],"
                + "\"citations\":[{\"chunkId\":null,\"paperId\":3,\"pageNumber\":5,\"quote\":\"原文\"}]}";

        AnswerPayload payload = parser.parse(raw, bundle, List.of(chunk()), 100);

        assertThat(payload).isNotNull();
        assertThat(payload.claims()).hasSize(2);
        ClaimView downgraded = payload.claims().get(0);
        assertThat(downgraded.kind()).isEqualTo("SYNTHESIS");
        assertThat(downgraded.downgraded()).isTrue();
        ClaimView kept = payload.claims().get(1);
        assertThat(kept.kind()).isEqualTo("FACT");
        assertThat(kept.downgraded()).isFalse();
        assertThat(payload.citations()).hasSize(1);
        assertThat(payload.citations().get(0).chunkId()).isEqualTo(9L);
    }

    @Test
    void invalidJsonShouldReturnNull() {
        assertThat(parser.parse("不是 JSON", bundle, List.of(chunk()), 10)).isNull();
        assertThat(parser.parse(null, bundle, List.of(chunk()), 10)).isNull();
    }

    @Test
    void missingClaimsShouldFallBackToEmptyList() {
        String raw = "{\"answer\":\"答案\",\"citations\":[]}";

        AnswerPayload payload = parser.parse(raw, bundle, List.of(chunk()), 10);

        assertThat(payload).isNotNull();
        assertThat(payload.claims()).isEmpty();
        assertThat(payload.citations()).isEmpty();
    }

    private RetrievalItem chunk() {
        return new RetrievalItem("CHUNK", 3L, 9L, null, 5, "2.1", null, null, "原文", 0.8, 0.7, 0.76);
    }
}
