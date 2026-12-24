package com.researchos.reference.search;

import com.researchos.reference.search.AcademicModels.AcademicWork;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CandidateMatcherTest {

    private final CandidateMatcher matcher = new CandidateMatcher();

    @Test
    void acceptsDoiExactCandidate() {
        AcademicWork work = work("Some Different Title", "10.1000/abc", List.of("Alice Zhang"), 2023, "Journal A");
        CandidateMatcher.Evaluation evaluation = matcher.evaluate("Core title", List.of("Other Author"), 2020,
                "Other Journal", work, true);
        assertThat(evaluation.accepted()).isTrue();
        assertThat(evaluation.doiExact()).isTrue();
        assertThat(evaluation.score()).isEqualTo(1.0);
    }

    @Test
    void acceptsTitleAuthorYearMatch() {
        AcademicWork work = work("Deep Industrial Image Anomaly Detection",
                "10.1007/s11633-023-1459-z", List.of("Jiaqi Liu", "Guoyang Xie"), 2023, "Machine Intelligence Research");
        CandidateMatcher.Evaluation evaluation = matcher.evaluate("Deep Industrial Image Anomaly Detection",
                List.of("J. Liu"), 2023, "Machine Intelligence Research", work, false);
        assertThat(evaluation.accepted()).isTrue();
        assertThat(evaluation.titleScore()).isGreaterThan(0.9);
        assertThat(evaluation.reason()).contains("核对通过");
    }

    @Test
    void acceptsTruncatedReferenceTitleWhenAuthorAndYearMatch() {
        AcademicWork work = work("Fully convolutional cross-scale-flows for image-based defect detection",
                null, List.of("Marco Rudolph", "Bastian Wandt", "Bodo Rosenhahn"), 2021,
                "Proceedings of the IEEE/CVF Winter Conference on Applications of Computer Vision");
        CandidateMatcher.Evaluation evaluation = matcher.evaluate(
                "Fully convolutional cross-scale-flows for image",
                List.of("M Rudolph", "B Wandt"), 2021, "WACV", work, false);
        assertThat(evaluation.accepted()).isTrue();
    }

    @Test
    void rejectsWrongAuthorOrWrongYear() {
        AcademicWork work = work("Deep Industrial Image Anomaly Detection", null,
                List.of("Someone Else"), 2023, "Machine Intelligence Research");
        CandidateMatcher.Evaluation wrongAuthor = matcher.evaluate("Deep Industrial Image Anomaly Detection",
                List.of("Jiaqi Liu"), 2023, null, work, false);
        assertThat(wrongAuthor.accepted()).isFalse();

        AcademicWork work2 = work("Deep Industrial Image Anomaly Detection", null,
                List.of("Jiaqi Liu"), 2015, "Machine Intelligence Research");
        CandidateMatcher.Evaluation wrongYear = matcher.evaluate("Deep Industrial Image Anomaly Detection",
                List.of("Jiaqi Liu"), 2023, null, work2, false);
        assertThat(wrongYear.accepted()).isFalse();
        assertThat(wrongYear.reason()).contains("年份");
    }

    @Test
    void selectBestChoosesHighestAcceptedScore() {
        AcademicWork weak = work("Industrial anomaly detection", null, List.of("Jiaqi Liu"), 2023, null);
        AcademicWork strong = work("Deep Industrial Image Anomaly Detection", null, List.of("Jiaqi Liu"), 2023, null);
        var result = matcher.selectBest("Deep Industrial Image Anomaly Detection", List.of("Jiaqi Liu"), 2023,
                null, List.of(weak, strong));
        assertThat(result).isPresent();
        assertThat(result.get().work().getTitle()).isEqualTo("Deep Industrial Image Anomaly Detection");
    }

    @Test
    void resolveBestReturnsAmbiguousWhenMultipleAcceptedCandidatesTie() {
        AcademicWork first = work("Deep Industrial Image Anomaly Detection", "10.1000/a",
                List.of("Jiaqi Liu"), 2023, "Machine Intelligence Research");
        first.setExternalId("W1");
        AcademicWork second = work("Deep Industrial Image Anomaly Detection", "10.1000/b",
                List.of("Jiaqi Liu"), 2023, "Machine Intelligence Research");
        second.setExternalId("W2");

        CandidateMatcher.Resolution ambiguous = matcher.resolveBest("Deep Industrial Image Anomaly Detection",
                List.of("Jiaqi Liu"), 2023, "Machine Intelligence Research", List.of(first, second));
        assertThat(ambiguous.outcome()).isEqualTo(CandidateMatcher.ResolutionOutcome.AMBIGUOUS);
        assertThat(ambiguous.accepted()).hasSize(2);

        CandidateMatcher.Resolution single = matcher.resolveBest("Deep Industrial Image Anomaly Detection",
                List.of("Jiaqi Liu"), 2023, "Machine Intelligence Research", List.of(first));
        assertThat(single.outcome()).isEqualTo(CandidateMatcher.ResolutionOutcome.MATCHED);

        AcademicWork unrelated = work("Completely Different Paper", null,
                List.of("Someone Else"), 2019, null);
        CandidateMatcher.Resolution none = matcher.resolveBest("Deep Industrial Image Anomaly Detection",
                List.of("Jiaqi Liu"), 2023, "Machine Intelligence Research", List.of(unrelated));
        assertThat(none.outcome()).isEqualTo(CandidateMatcher.ResolutionOutcome.NOT_FOUND);
    }

    @Test
    void normalizesDoiPrefixes() {
        assertThat(CandidateMatcher.normalizeDoi("https://doi.org/10.1000/ABC")).isEqualTo("10.1000/ABC");
        assertThat(CandidateMatcher.normalizeDoi("doi: 10.1000/abc")).isEqualTo("10.1000/abc");
        assertThat(CandidateMatcher.normalizeDoi("  ")).isNull();
    }

    private AcademicWork work(String title, String doi, List<String> authors, Integer year, String journal) {
        AcademicWork work = new AcademicWork();
        work.setTitle(title);
        work.setDoi(doi);
        work.setAuthors(authors);
        work.setYear(year);
        work.setJournal(journal);
        return work;
    }
}
