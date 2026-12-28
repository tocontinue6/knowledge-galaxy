package com.researchos.agent.answer;

import com.researchos.agent.dto.ClaimView;
import com.researchos.retrieval.dto.RetrievalItem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 回答解析：容错解析与引文回填（strict quote 匹配），断言裁决交由 AnswerValidator。
 */
class AnswerParserTest {

    private final AnswerParser parser = new AnswerParser();

    @Test
    void shouldParseClaimsAndBackfillCitationByQuote() {
        String raw = "{\"answer\":\"答案\",\"claims\":["
                + "{\"text\":\"结论一\",\"kind\":\"FACT\",\"evidenceRefs\":[2]},"
                + "{\"text\":\"结论二\",\"kind\":\"HYPOTHESIS\",\"evidenceRefs\":[]}],"
                + "\"citations\":[{\"chunkId\":null,\"paperId\":3,\"pageNumber\":5,\"quote\":\"原文\"}]}";

        AnswerPayload payload = parser.parse(raw, List.of(chunk()), 100);

        assertThat(payload).isNotNull();
        assertThat(payload.claims()).hasSize(2);
        // 解析器只负责结构转换，不做 FACT 降级裁决
        ClaimView fact = payload.claims().get(0);
        assertThat(fact.kind()).isEqualTo("FACT");
        assertThat(fact.downgraded()).isFalse();
        assertThat(payload.claims().get(1).kind()).isEqualTo("HYPOTHESIS");
        assertThat(payload.citations()).hasSize(1);
        assertThat(payload.citations().get(0).chunkId()).isEqualTo(9L);
    }

    @Test
    void shouldNotBackfillChunkWhenQuoteDoesNotMatch() {
        String raw = "{\"answer\":\"答案\",\"citations\":["
                + "{\"chunkId\":null,\"paperId\":3,\"pageNumber\":5,\"quote\":\"不存在的片段\"}]}";

        AnswerPayload payload = parser.parse(raw, List.of(chunk()), 10);

        assertThat(payload).isNotNull();
        // 旧的按 paperId/页码兜底回填已移除：quote 不匹配时不回填
        assertThat(payload.citations()).isEmpty();
    }

    @Test
    void shouldBackfillWhenQuoteMatchesButPageDiffers() {
        String raw = "{\"answer\":\"答案\",\"citations\":["
                + "{\"chunkId\":null,\"paperId\":3,\"pageNumber\":7,\"quote\":\"原文\"}]}";

        AnswerPayload payload = parser.parse(raw, List.of(chunk()), 10);

        assertThat(payload).isNotNull();
        assertThat(payload.citations()).hasSize(1);
        assertThat(payload.citations().get(0).chunkId()).isEqualTo(9L);
    }

    @Test
    void shouldRejectBackfillWhenPaperDiffers() {
        String raw = "{\"answer\":\"答案\",\"citations\":["
                + "{\"chunkId\":null,\"paperId\":99,\"pageNumber\":5,\"quote\":\"原文\"}]}";

        AnswerPayload payload = parser.parse(raw, List.of(chunk()), 10);

        assertThat(payload).isNotNull();
        assertThat(payload.citations()).isEmpty();
    }

    @Test
    void invalidJsonShouldReturnNull() {
        assertThat(parser.parse("不是 JSON", List.of(chunk()), 10)).isNull();
        assertThat(parser.parse(null, List.of(chunk()), 10)).isNull();
    }

    @Test
    void missingClaimsShouldFallBackToEmptyList() {
        String raw = "{\"answer\":\"答案\",\"citations\":[]}";

        AnswerPayload payload = parser.parse(raw, List.of(chunk()), 10);

        assertThat(payload).isNotNull();
        assertThat(payload.claims()).isEmpty();
        assertThat(payload.citations()).isEmpty();
    }

    private RetrievalItem chunk() {
        return new RetrievalItem("CHUNK", 3L, 9L, null, 5, "2.1", null, null, "原文", 0.8, 0.7, 0.76);
    }
}
