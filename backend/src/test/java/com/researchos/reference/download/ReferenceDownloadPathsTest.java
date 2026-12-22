package com.researchos.reference.download;

import com.researchos.reference.ReferencePaper;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceDownloadPathsTest {

    @Test
    void sanitizesIllegalCharactersAndTraversalSegments() {
        String folder = ReferenceDownloadPaths.coreFolderName("../Core:Paper\u0000", 7L);
        assertThat(folder).doesNotContain("/", ":", "\u0000", "..");
        assertThat(folder).contains("Core_Paper");

        ReferencePaper reference = new ReferencePaper();
        reference.setId(9L);
        reference.setReferenceIndex(2);
        reference.setTitle("A/B:C*D?\"E<F>G|H.pdf");
        String fileName = ReferenceDownloadPaths.referenceFileName(reference);
        assertThat(fileName).endsWith(".pdf");
        assertThat(fileName).doesNotContainAnyWhitespaces().doesNotContain("/", ":", "*", "?", "\"", "<", ">", "|");
        assertThat(fileName).isEqualTo("A_B_C_D__E_F_G_H.pdf");
    }

    @Test
    void fallsBackAndHandlesReservedNamesAndLength() {
        assertThat(ReferenceDownloadPaths.coreFolderName("   ", 12L)).isEqualTo("核心论文-12");
        assertThat(ReferenceDownloadPaths.sanitize("CON", "fallback", 80)).isEqualTo("_CON");
        assertThat(ReferenceDownloadPaths.sanitize("...", "fallback", 80)).isEqualTo("fallback");

        ReferencePaper reference = new ReferencePaper();
        reference.setId(5L);
        reference.setReferenceIndex(3);
        reference.setTitle("x".repeat(150));
        String fileName = ReferenceDownloadPaths.referenceFileName(reference);
        assertThat(fileName.length()).isLessThanOrEqualTo(104);
        assertThat(fileName).endsWith(".pdf");
    }

    @Test
    void resolvesUniqueStorageKeyWithSuffixOnCollision() {
        Set<String> existing = Set.of(
                "projects/42/Core/关联文献/Cited Paper.pdf",
                "projects/42/Core/关联文献/Cited Paper (2).pdf");
        String key = ReferenceDownloadPaths.uniqueStorageKey(42L, "Core", "Cited Paper.pdf", existing::contains);
        assertThat(key).isEqualTo("projects/42/Core/关联文献/Cited Paper (3).pdf");
    }
}
