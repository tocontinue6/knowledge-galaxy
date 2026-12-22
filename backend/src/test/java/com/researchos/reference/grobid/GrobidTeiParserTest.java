package com.researchos.reference.grobid;

import com.researchos.common.exception.BusinessException;
import com.researchos.reference.grobid.GrobidModels.GrobidDocument;
import com.researchos.reference.grobid.GrobidModels.GrobidReference;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GrobidTeiParserTest {

    private final GrobidTeiParser parser = new GrobidTeiParser();

    private static final String SAMPLE_TEI = """
            <?xml version="1.0" encoding="UTF-8"?>
            <TEI xmlns="http://www.tei-c.org/ns/1.0">
              <teiHeader>
                <fileDesc>
                  <titleStmt><title type="main">Core Paper Title</title></titleStmt>
                  <sourceDesc>
                    <biblStruct>
                      <analytic>
                        <title level="a">Core Paper Title</title>
                        <author><persName><forename>Alice</forename><surname>Zhang</surname></persName></author>
                        <author><persName><forename>Bob</forename><surname>Li</surname></persName></author>
                        <idno type="DOI">10.1000/core.2023</idno>
                      </analytic>
                      <monogr>
                        <title>Journal of Testing</title>
                        <imprint><date type="published" when="2023">2023</date></imprint>
                      </monogr>
                    </biblStruct>
                  </sourceDesc>
                </fileDesc>
              </teiHeader>
              <text>
                <body>
                  <div>
                    <p>Recent methods <ref type="bibr" target="#b0">[1]</ref> improve accuracy significantly. Another sentence.</p>
                    <p>As shown in <ref type="bibr" target="#b0 #b1">[1, 2]</ref>, both works are relevant.</p>
                  </div>
                  <div type="references">
                    <listBibl>
                      <biblStruct xml:id="b0">
                        <analytic>
                          <title level="a">Deep Industrial Image Anomaly Detection</title>
                          <author><persName><forename>Jiaqi</forename><surname>Liu</surname></persName></author>
                          <author><persName><forename>Guoyang</forename><surname>Xie</surname></persName></author>
                          <idno type="DOI">https://doi.org/10.1007/s11633-023-1423-y</idno>
                        </analytic>
                        <monogr>
                          <title>Machine Intelligence Research</title>
                          <imprint><date type="published" when="2023">2023</date></imprint>
                        </monogr>
                        <note type="raw_reference">Jiaqi Liu, Guoyang Xie. Deep Industrial Image Anomaly Detection. 2023.</note>
                      </biblStruct>
                      <biblStruct xml:id="b1">
                        <monogr>
                          <title level="m">A Review of Predictive Med-[188] ical Images</title>
                          <author><persName><forename>Ross</forename><surname>Wightman</surname></persName></author>
                          <imprint><date>2022</date></imprint>
                        </monogr>
                        <note type="raw_reference">Ross Wightman. A Review of Predictive Med- [188] ical Images. [53]</note>
                      </biblStruct>
                      <biblStruct xml:id="b2">
                        <analytic><title>Incomplete entry without other fields</title></analytic>
                      </biblStruct>
                      <biblStruct/>
                    </listBibl>
                  </div>
                </body>
              </text>
            </TEI>
            """;

    @Test
    void parsesHeaderReferencesAndCitationContexts() {
        GrobidDocument doc = parser.parse(SAMPLE_TEI);

        assertThat(doc.header().title()).isEqualTo("Core Paper Title");
        assertThat(doc.header().authors()).containsExactly("Alice Zhang", "Bob Li");
        assertThat(doc.header().year()).isEqualTo(2023);
        assertThat(doc.header().doi()).isEqualTo("10.1000/core.2023");

        assertThat(doc.references()).hasSize(3);
        GrobidReference first = doc.references().get(0);
        assertThat(first.index()).isEqualTo(1);
        assertThat(first.teiId()).isEqualTo("b0");
        assertThat(first.title()).isEqualTo("Deep Industrial Image Anomaly Detection");
        assertThat(first.authors()).containsExactly("Jiaqi Liu", "Guoyang Xie");
        assertThat(first.year()).isEqualTo(2023);
        assertThat(first.doi()).isEqualTo("10.1007/s11633-023-1423-y");
        assertThat(first.journal()).isEqualTo("Machine Intelligence Research");
        assertThat(first.referenceText()).contains("Deep Industrial Image Anomaly Detection");
        assertThat(first.citationContexts()).hasSize(2);
        assertThat(first.citationContexts().get(0)).contains("Recent methods").contains("[1]")
                .contains("improve accuracy significantly");

        GrobidReference second = doc.references().get(1);
        assertThat(second.index()).isEqualTo(2);
        assertThat(second.title()).isEqualTo("A Review of Predictive Medical Images");
        assertThat(second.year()).isEqualTo(2022);
        assertThat(second.doi()).isNull();
        assertThat(second.referenceText()).contains("[188]").contains("[53]");
        assertThat(second.citationContexts()).isNotEmpty();

        GrobidReference third = doc.references().get(2);
        assertThat(third.index()).isEqualTo(3);
        assertThat(third.title()).isEqualTo("Incomplete entry without other fields");
        assertThat(third.authors()).isEmpty();
        assertThat(third.year()).isNull();
        assertThat(third.doi()).isNull();
        assertThat(third.citationContexts()).isEmpty();
    }

    @Test
    void rejectsDoctypeAndExternalEntities() {
        String xxe = """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE TEI [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
                <TEI xmlns="http://www.tei-c.org/ns/1.0"><text><body><p>&xxe;</p></body></text></TEI>
                """;
        assertThatThrownBy(() -> parser.parse(xxe))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("TEI");
    }

    @Test
    void rejectsBlankOrBrokenXml() {
        assertThatThrownBy(() -> parser.parse("  ")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> parser.parse("<TEI><text>")).isInstanceOf(BusinessException.class);
    }

    @Test
    void missingReferenceSectionReturnsEmptyList() {
        String tei = """
                <?xml version="1.0" encoding="UTF-8"?>
                <TEI xmlns="http://www.tei-c.org/ns/1.0">
                  <teiHeader><fileDesc><titleStmt><title>No Refs</title></titleStmt></fileDesc></teiHeader>
                  <text><body><div><p>Body only <ref type="bibr" target="#b0">[1]</ref>.</p></div></body></text>
                </TEI>
                """;
        GrobidDocument doc = parser.parse(tei);
        assertThat(doc.references()).isEqualTo(List.of());
        assertThat(doc.header().title()).isEqualTo("No Refs");
    }
}
