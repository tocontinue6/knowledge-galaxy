package com.researchos.literature.parse;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DOCX 段落抽取单元测试：验证段落序号连续、标题层级入栈生成标题路径、正文继承当前路径。
 */
class DocxParsePipelineTest {

    @Test
    void extractParagraphsShouldBuildHeadingPath() throws Exception {
        try (XWPFDocument document = new XWPFDocument()) {
            heading(document, "Heading1", "1 引言");
            body(document, "研究背景与问题定义。");
            heading(document, "Heading2", "1.1 研究现状");
            body(document, "现有工作在跨数据集验证上仍有不足。");

            List<DocxParsePipeline.DocxParagraph> paragraphs =
                    DocxParsePipeline.extractParagraphs(document);

            assertThat(paragraphs).hasSize(4);
            assertThat(paragraphs.get(0).index()).isEqualTo(1);
            assertThat(paragraphs.get(0).heading()).isTrue();
            assertThat(paragraphs.get(1).headingPath()).isEqualTo("1 引言");
            assertThat(paragraphs.get(3).headingPath()).isEqualTo("1 引言 > 1.1 研究现状");
            assertThat(paragraphs.get(3).heading()).isFalse();
        }
    }

    @Test
    void blankParagraphsShouldBeSkippedAndIndexStayContiguous() throws Exception {
        try (XWPFDocument document = new XWPFDocument()) {
            body(document, "第一段正文。");
            body(document, "   ");
            body(document, "第二段正文。");

            List<DocxParsePipeline.DocxParagraph> paragraphs =
                    DocxParsePipeline.extractParagraphs(document);

            assertThat(paragraphs).hasSize(2);
            assertThat(paragraphs.get(1).index()).isEqualTo(2);
            assertThat(paragraphs.get(1).text()).isEqualTo("第二段正文。");
        }
    }

    private void heading(XWPFDocument document, String style, String text) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setStyle(style);
        paragraph.createRun().setText(text);
    }

    private void body(XWPFDocument document, String text) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.createRun().setText(text);
    }
}
