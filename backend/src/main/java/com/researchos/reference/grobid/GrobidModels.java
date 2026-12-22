package com.researchos.reference.grobid;

import java.util.List;

/**
 * GROBID TEI 解析后的统一对象。字段允许为空，缺失信息不做猜测补全。
 */
public final class GrobidModels {

    private GrobidModels() {
    }

    /** 核心论文头部元数据（来源：TEI sourceDesc）。 */
    public record GrobidHeader(String title, List<String> authors, Integer year, String doi) {
    }

    /** 单条直接参考文献。 */
    public record GrobidReference(
            int index,
            String teiId,
            String title,
            List<String> authors,
            Integer year,
            String doi,
            String journal,
            String referenceText,
            List<String> citationContexts) {
    }

    /** 一次 GROBID 全文本解析结果。 */
    public record GrobidDocument(GrobidHeader header, List<GrobidReference> references) {
    }
}
