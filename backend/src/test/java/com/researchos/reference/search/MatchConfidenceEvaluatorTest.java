package com.researchos.reference.search;

import com.researchos.reference.ReferencePaper;
import com.researchos.reference.search.AcademicModels.AcademicWork;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MatchConfidenceEvaluatorTest {

    private final CandidateMatcher matcher = new CandidateMatcher();
    private final MatchConfidenceEvaluator evaluator = new MatchConfidenceEvaluator();

    @Test
    void doiExactWithMatchingTitleIsHigh() {
        AcademicWork candidate = work("Deep Industrial Image Anomaly Detection", "10.1007/s11633-023-1459-z",
                List.of("Jiaqi Liu"), 2023);
        CandidateMatcher.Evaluation evaluation = matcher.evaluate(
                "Deep Industrial Image Anomaly Detection", List.of("Jiaqi Liu"), 2023, "Machine Intelligence Research",
                candidate, true);

        MatchConfidenceEvaluator.Assessment assessment = evaluator.assessCandidate("DOI", evaluation,
                "Deep Industrial Image Anomaly Detection", List.of("Jiaqi Liu"), 2023,
                candidate.getTitle(), candidate.getAuthors(), candidate.getYear());

        assertThat(assessment.matchStatus()).isEqualTo("MATCHED");
        assertThat(assessment.matchConfidence()).isEqualTo("HIGH");
        assertThat(assessment.reason()).contains("DOI 一致");
    }

    @Test
    void doiExactWithoutTitleIsMediumCandidate() {
        AcademicWork candidate = work("Deep Industrial Image Anomaly Detection", "10.1007/s11633-023-1459-z",
                List.of("Jiaqi Liu"), 2023);
        CandidateMatcher.Evaluation evaluation = matcher.evaluate(
                null, List.of("Jiaqi Liu"), 2023, null, candidate, true);

        MatchConfidenceEvaluator.Assessment assessment = evaluator.assessCandidate("DOI", evaluation,
                null, List.of("Jiaqi Liu"), 2023,
                candidate.getTitle(), candidate.getAuthors(), candidate.getYear());

        assertThat(assessment.matchStatus()).isEqualTo("CANDIDATE");
        assertThat(assessment.matchConfidence()).isEqualTo("MEDIUM");
        assertThat(assessment.reason()).contains("标题信息缺失");
    }

    @Test
    void titleAuthorAndYearAllConsistentIsHigh() {
        AcademicWork candidate = work("Multi-Hierarchical Contrastive Learning", null,
                List.of("Jiaqi Liu"), 2025);
        CandidateMatcher.Evaluation evaluation = matcher.evaluate(
                "Multi-Hierarchical Contrastive Learning", List.of("Jiaqi Liu"), 2025, "CVPR",
                candidate, false);

        MatchConfidenceEvaluator.Assessment assessment = evaluator.assessCandidate("TITLE", evaluation,
                "Multi-Hierarchical Contrastive Learning", List.of("Jiaqi Liu"), 2025,
                candidate.getTitle(), candidate.getAuthors(), candidate.getYear());

        assertThat(assessment.matchStatus()).isEqualTo("MATCHED");
        assertThat(assessment.matchConfidence()).isEqualTo("HIGH");
    }

    @Test
    void yearMismatchOrMissingAuthorIsMedium() {
        AcademicWork candidate = work("Multi-Hierarchical Contrastive Learning", null,
                List.of("Jiaqi Liu"), 2025);
        CandidateMatcher.Evaluation yearDiff = matcher.evaluate(
                "Multi-Hierarchical Contrastive Learning", List.of("Jiaqi Liu"), 2023, "CVPR",
                candidate, false);
        MatchConfidenceEvaluator.Assessment byYear = evaluator.assessCandidate("TITLE", yearDiff,
                "Multi-Hierarchical Contrastive Learning", List.of("Jiaqi Liu"), 2023,
                candidate.getTitle(), candidate.getAuthors(), candidate.getYear());
        assertThat(byYear.matchStatus()).isEqualTo("CANDIDATE");
        assertThat(byYear.matchConfidence()).isEqualTo("MEDIUM");
        assertThat(byYear.reason()).contains("年份不一致");

        CandidateMatcher.Evaluation missingAuthor = matcher.evaluate(
                "Multi-Hierarchical Contrastive Learning", List.of(), 2025, "CVPR",
                candidate, false);
        MatchConfidenceEvaluator.Assessment byAuthor = evaluator.assessCandidate("TITLE", missingAuthor,
                "Multi-Hierarchical Contrastive Learning", List.of(), 2025,
                candidate.getTitle(), candidate.getAuthors(), candidate.getYear());
        assertThat(byAuthor.matchStatus()).isEqualTo("CANDIDATE");
        assertThat(byAuthor.matchConfidence()).isEqualTo("MEDIUM");
        assertThat(byAuthor.reason()).contains("作者信息缺失");
    }

    @Test
    void rejectedCandidateIsLowFailed() {
        AcademicWork candidate = work("Deep Industrial Image Anomaly Detection", null,
                List.of("Someone Else"), 2020);
        CandidateMatcher.Evaluation evaluation = matcher.evaluate(
                "Deep Industrial Image Anomaly Detection", List.of("Jiaqi Liu"), 2023, null,
                candidate, false);

        MatchConfidenceEvaluator.Assessment assessment = evaluator.assessCandidate("TITLE", evaluation,
                "Deep Industrial Image Anomaly Detection", List.of("Jiaqi Liu"), 2023,
                candidate.getTitle(), candidate.getAuthors(), candidate.getYear());

        assertThat(assessment.matchStatus()).isEqualTo("FAILED");
        assertThat(assessment.matchConfidence()).isEqualTo("LOW");
    }

    @Test
    void storedSnapshotCanBeReassessedForLegacyAndNewRecords() {
        ReferencePaper legacyDoi = new ReferencePaper();
        legacyDoi.setMatchStatus("CANDIDATE");
        legacyDoi.setSearchCandidate("{\"matchedBy\":\"DOI\",\"titleScore\":0.95}");
        assertThat(evaluator.assessStored(legacyDoi).matchStatus()).isEqualTo("MATCHED");
        assertThat(evaluator.assessStored(legacyDoi).matchConfidence()).isEqualTo("HIGH");

        ReferencePaper legacyTitle = new ReferencePaper();
        legacyTitle.setMatchStatus("CANDIDATE");
        legacyTitle.setSearchCandidate("{\"matchedBy\":\"TITLE\",\"titleScore\":0.9,\"authorScore\":0.0,\"yearScore\":1.0}");
        assertThat(evaluator.assessStored(legacyTitle).matchStatus()).isEqualTo("CANDIDATE");
        assertThat(evaluator.assessStored(legacyTitle).matchConfidence()).isEqualTo("MEDIUM");

        ReferencePaper stored = new ReferencePaper();
        stored.setMatchStatus("CANDIDATE");
        stored.setSearchCandidate("{\"matchedBy\":\"DOI\",\"matchConfidence\":\"HIGH\",\"matchConfidenceReason\":\"ok\"}");
        assertThat(evaluator.assessStored(stored).matchStatus()).isEqualTo("MATCHED");

        ReferencePaper failed = new ReferencePaper();
        failed.setMatchStatus("FAILED");
        assertThat(evaluator.assessStored(failed).matchStatus()).isEqualTo("FAILED");
        assertThat(evaluator.assessStored(failed).matchConfidence()).isEqualTo("LOW");

        ReferencePaper unmatched = new ReferencePaper();
        unmatched.setMatchStatus("UNMATCHED");
        assertThat(evaluator.assessStored(unmatched)).isNull();
    }

    private AcademicWork work(String title, String doi, List<String> authors, Integer year) {
        AcademicWork work = new AcademicWork();
        work.setTitle(title);
        work.setDoi(doi);
        work.setAuthors(authors);
        work.setYear(year);
        return work;
    }
}
