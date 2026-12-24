package com.researchos.reference.search;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.literature.PaperService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.dto.ReferenceSearchBatchResponse;
import com.researchos.reference.dto.ReferenceSearchItemResponse;
import com.researchos.reference.mapper.ReferencePaperMapper;
import com.researchos.reference.search.AcademicModels.AcademicWork;
import com.researchos.reference.search.CandidateMatcher.Evaluation;
import com.researchos.reference.search.CandidateMatcher.ScoredWork;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * 学术检索编排服务（阶段 3）。
 *
 * 检索顺序（指令 §2.3）：
 * 1. 有 DOI：Crossref 精确查询；
 * 2. 无 DOI：Crossref 按标题检索，用作者、年份、期刊核对（候选校验）；
 * 3. OpenAlex 补充开放获取状态与全文位置（并在 Crossref 无法定位时辅助标题检索）；
 * 4. 仍无法确认时使用 Semantic Scholar；
 * 5. 有 DOI 时使用 Unpaywall 查询公开全文。
 *
 * 单个数据源失败只记录告警/错误，不中断当前条目；批量检索时单条失败也不中断其他条目。
 * 命中后按 §2.4 写入匹配置信度：HIGH → MATCHED（自动确认），MEDIUM → CANDIDATE（保留候选），
 * 无可靠候选 → FAILED + LOW；AI 重要程度分析由阶段 4 的参考分析任务另行完成。
 */
@Service
public class ReferenceSearchService {

    private static final Logger log = LoggerFactory.getLogger(ReferenceSearchService.class);
    private static final String STATUS_FOUND = "FOUND";
    private static final String STATUS_NO_MATCH = "NO_MATCH";
    private static final String STATUS_ERROR = "ERROR";
    private static final String MATCH_FAILED = "FAILED";
    private static final String MATCH_UNMATCHED = "UNMATCHED";

    private final PaperService paperService;
    private final ReferencePaperMapper referencePaperMapper;
    private final CrossrefClient crossrefClient;
    private final OpenAlexClient openAlexClient;
    private final SemanticScholarClient semanticScholarClient;
    private final UnpaywallClient unpaywallClient;
    private final CandidateMatcher candidateMatcher;
    private final MatchConfidenceEvaluator matchConfidenceEvaluator;
    private final AcademicSearchProperties properties;

    public ReferenceSearchService(PaperService paperService, ReferencePaperMapper referencePaperMapper,
                                  CrossrefClient crossrefClient, OpenAlexClient openAlexClient,
                                  SemanticScholarClient semanticScholarClient, UnpaywallClient unpaywallClient,
                                  CandidateMatcher candidateMatcher,
                                  MatchConfidenceEvaluator matchConfidenceEvaluator,
                                  AcademicSearchProperties properties) {
        this.paperService = paperService;
        this.referencePaperMapper = referencePaperMapper;
        this.crossrefClient = crossrefClient;
        this.openAlexClient = openAlexClient;
        this.semanticScholarClient = semanticScholarClient;
        this.unpaywallClient = unpaywallClient;
        this.candidateMatcher = candidateMatcher;
        this.matchConfidenceEvaluator = matchConfidenceEvaluator;
        this.properties = properties;
    }

    /** 单条引用文献检索并回写数据库。 */
    public ReferenceSearchItemResponse searchOne(Long projectId, Long corePaperId, Long referenceId,
                                                 Long userId, String roleCode) {
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        ReferencePaper reference = referencePaperMapper.selectOne(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getId, referenceId)
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getDeleted, 0L));
        if (reference == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "引用文献不存在");
        }
        return searchAndPersist(reference, userId);
    }

    /** 批量检索：referenceIds 为空时处理该核心论文下全部有效引用文献。 */
    public ReferenceSearchBatchResponse searchBatch(Long projectId, Long corePaperId, List<Long> referenceIds,
                                                    Long userId, String roleCode) {
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        List<ReferencePaper> targets = resolveTargets(projectId, corePaperId, referenceIds);
        if (targets.isEmpty()) {
            return new ReferenceSearchBatchResponse(projectId, corePaperId, 0, 0, 0, 0, List.of());
        }

        int concurrency = Math.max(1, Math.min(properties.getConcurrency(), 8));
        concurrency = Math.min(concurrency, targets.size());
        List<ReferenceSearchItemResponse> items = new ArrayList<>();
        if (concurrency <= 1) {
            for (ReferencePaper target : targets) {
                items.add(searchAndPersist(target, userId));
            }
        } else {
            ExecutorService executor = Executors.newFixedThreadPool(concurrency, new NamedThreadFactory());
            try {
                List<Future<ReferenceSearchItemResponse>> futures = new ArrayList<>();
                for (ReferencePaper target : targets) {
                    futures.add(executor.submit(() -> searchAndPersist(target, userId)));
                }
                for (int i = 0; i < futures.size(); i++) {
                    ReferencePaper target = targets.get(i);
                    try {
                        items.add(futures.get(i).get());
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        items.add(errorItem(target, "检索任务被中断"));
                        break;
                    } catch (ExecutionException ex) {
                        Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                        log.warn("引用文献检索任务异常 referenceId={} error={}", target.getId(), cause.getClass().getSimpleName());
                        items.add(errorItem(target, "检索任务异常：" + safeMessage(cause)));
                    }
                }
            } finally {
                executor.shutdownNow();
            }
        }

        int found = 0;
        int noMatch = 0;
        int error = 0;
        for (ReferenceSearchItemResponse item : items) {
            switch (item.status()) {
                case STATUS_FOUND -> found++;
                case STATUS_NO_MATCH -> noMatch++;
                default -> error++;
            }
        }
        log.info("学术检索完成 projectId={} corePaperId={} total={} found={} noMatch={} error={}",
                projectId, corePaperId, items.size(), found, noMatch, error);
        return new ReferenceSearchBatchResponse(projectId, corePaperId, items.size(), found, noMatch, error, items);
    }

    private List<ReferencePaper> resolveTargets(Long projectId, Long corePaperId, List<Long> referenceIds) {
        LambdaQueryWrapper<ReferencePaper> wrapper = new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getDeleted, 0L)
                .orderByAsc(ReferencePaper::getReferenceIndex)
                .orderByAsc(ReferencePaper::getId);
        if (referenceIds == null || referenceIds.isEmpty()) {
            return referencePaperMapper.selectList(wrapper);
        }
        List<Long> uniqueIds = referenceIds.stream().filter(Objects::nonNull).distinct().toList();
        if (uniqueIds.isEmpty()) {
            return referencePaperMapper.selectList(wrapper);
        }
        List<ReferencePaper> found = referencePaperMapper.selectList(wrapper.in(ReferencePaper::getId, uniqueIds));
        if (found.size() != uniqueIds.size()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "部分引用文献不属于当前核心论文或已删除");
        }
        return found;
    }

    // ------------------------------------------------------------------ 单个条目检索与入库

    ReferenceSearchItemResponse searchAndPersist(ReferencePaper reference, Long userId) {
        List<String> refAuthors = toStringList(reference.getAuthors());
        String originalTitle = reference.getTitle();
        String originalRawDoi = reference.getDoi();
        Integer originalYear = reference.getYear();
        String originalJournal = reference.getJournal();
        String originalDoi = CandidateMatcher.normalizeDoi(originalRawDoi);
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        boolean[] responded = {false};

        AcademicWork best = null;
        String primarySource = null;
        String matchedBy = null;
        Evaluation bestEvaluation = null;
        AcademicWork openAlexWork = null;
        AcademicWork semanticScholarWork = null;

        // 1. 有 DOI：Crossref 精确查询；Crossref 失败/未命中时 OpenAlex 按 DOI 补充
        if (originalDoi != null) {
            Optional<AcademicWork> crWork = safeCall(CrossrefClient.PROVIDER, "DOI 查询",
                    () -> crossrefClient.findByDoi(originalDoi), errors, responded);
            if (crWork.isPresent()) {
                Evaluation evaluation = candidateMatcher.evaluate(reference.getTitle(), refAuthors,
                        reference.getYear(), reference.getJournal(), crWork.get(), true);
                if (evaluation.accepted()) {
                    best = crWork.get();
                    primarySource = CrossrefClient.PROVIDER;
                    matchedBy = "DOI";
                    bestEvaluation = evaluation;
                }
            }
            if (best == null) {
                Optional<AcademicWork> oaWork = safeCall(OpenAlexClient.PROVIDER, "DOI 查询",
                        () -> openAlexClient.findByDoi(originalDoi), errors, responded);
                if (oaWork.isPresent()) {
                    openAlexWork = oaWork.get();
                    Evaluation evaluation = candidateMatcher.evaluate(reference.getTitle(), refAuthors,
                            reference.getYear(), reference.getJournal(), oaWork.get(), true);
                    if (evaluation.accepted()) {
                        best = oaWork.get();
                        primarySource = OpenAlexClient.PROVIDER;
                        matchedBy = "DOI";
                        bestEvaluation = evaluation;
                    }
                }
            }
        } else {
            String title = reference.getTitle();
            if (title == null || title.isBlank()) {
                warnings.add("缺少标题与 DOI，无法执行检索");
            } else {
                // 2. 无 DOI：Crossref 按标题检索，并用作者、年份、期刊核对
                List<AcademicWork> crList = safeSearch(CrossrefClient.PROVIDER, "标题检索",
                        () -> crossrefClient.searchByTitle(title, 5), errors, responded);
                Optional<ScoredWork> crBest = candidateMatcher.selectBest(reference.getTitle(), refAuthors,
                        reference.getYear(), reference.getJournal(), crList);
                if (crBest.isPresent()) {
                    best = crBest.get().work();
                    primarySource = CrossrefClient.PROVIDER;
                    matchedBy = "TITLE";
                    bestEvaluation = crBest.get().evaluation();
                }
                // 3. OpenAlex 标题检索兜底（Crossref 不可用或未命中）
                if (best == null) {
                    List<AcademicWork> oaList = safeSearch(OpenAlexClient.PROVIDER, "标题检索",
                            () -> openAlexClient.searchByTitle(title, 5), errors, responded);
                    Optional<ScoredWork> oaBest = candidateMatcher.selectBest(reference.getTitle(), refAuthors,
                            reference.getYear(), reference.getJournal(), oaList);
                    if (oaBest.isPresent()) {
                        best = oaBest.get().work();
                        primarySource = OpenAlexClient.PROVIDER;
                        matchedBy = "TITLE";
                        bestEvaluation = oaBest.get().evaluation();
                        openAlexWork = best;
                    }
                }
            }
        }

        // 4. 仍无法确认：Semantic Scholar
        if (best == null) {
            if (originalDoi != null) {
                Optional<AcademicWork> s2Work = safeCall(SemanticScholarClient.PROVIDER, "DOI 查询",
                        () -> semanticScholarClient.findByDoi(originalDoi), errors, responded);
                if (s2Work.isPresent()) {
                    Evaluation evaluation = candidateMatcher.evaluate(reference.getTitle(), refAuthors,
                            reference.getYear(), reference.getJournal(), s2Work.get(), true);
                    if (evaluation.accepted()) {
                        best = s2Work.get();
                        primarySource = SemanticScholarClient.PROVIDER;
                        matchedBy = "DOI";
                        bestEvaluation = evaluation;
                        semanticScholarWork = s2Work.get();
                    }
                }
            } else if (reference.getTitle() != null && !reference.getTitle().isBlank()) {
                List<AcademicWork> s2List = safeSearch(SemanticScholarClient.PROVIDER, "标题检索",
                        () -> semanticScholarClient.search(reference.getTitle(), 5), errors, responded);
                Optional<ScoredWork> s2Best = candidateMatcher.selectBest(reference.getTitle(), refAuthors,
                        reference.getYear(), reference.getJournal(), s2List);
                if (s2Best.isPresent()) {
                    best = s2Best.get().work();
                    primarySource = SemanticScholarClient.PROVIDER;
                    matchedBy = "TITLE";
                    bestEvaluation = s2Best.get().evaluation();
                    semanticScholarWork = best;
                }
            }
        }

        // 补充阶段：OpenAlex OA 信息 + Unpaywall 公开全文
        if (best != null) {
            String resolvedDoi = CandidateMatcher.normalizeDoi(best.getDoi());
            if (openAlexWork == null && resolvedDoi != null) {
                Optional<AcademicWork> oaWork = safeCall(OpenAlexClient.PROVIDER, "DOI 补充信息",
                        () -> openAlexClient.findByDoi(resolvedDoi), errors, responded);
                if (oaWork.isPresent()) {
                    openAlexWork = oaWork.get();
                }
            }
            if (openAlexWork != null) {
                best.supplement(openAlexWork);
            }
            String unpaywallDoi = CandidateMatcher.normalizeDoi(best.getDoi());
            if (unpaywallDoi == null) {
                warnings.add("无 DOI，跳过 Unpaywall 公开全文查询");
            } else if (!unpaywallClient.isConfigured()) {
                warnings.add("UNPAYWALL 未配置邮箱，跳过公开全文查询");
            } else {
                Optional<AcademicWork> unpaywallWork = safeCall(UnpaywallClient.PROVIDER, "查询",
                        () -> unpaywallClient.findByDoi(unpaywallDoi), errors, responded);
                unpaywallWork.ifPresent(best::supplement);
            }
        }

        String message = joinMessages(errors, warnings);
        if (best != null) {
            MatchConfidenceEvaluator.Assessment assessment = matchConfidenceEvaluator.assessCandidate(
                    matchedBy, bestEvaluation, originalTitle, refAuthors, originalYear,
                    best.getTitle(), best.getAuthors(), best.getYear());
            applyMatch(reference, best, primarySource, matchedBy, bestEvaluation, assessment,
                    openAlexWork, semanticScholarWork, errors, warnings,
                    originalTitle, originalRawDoi, refAuthors, originalYear, originalJournal);
            reference.setUpdatedAt(LocalDateTime.now());
            reference.setUpdatedBy(userId);
            referencePaperMapper.updateById(reference);
            log.info("引用文献检索命中 referenceId={} provider={} matchedBy={} confidence={} status={}",
                    reference.getId(), primarySource, matchedBy,
                    assessment.matchConfidence(), assessment.matchStatus());
            return toItem(reference, STATUS_FOUND, message);
        }

        if (!errors.isEmpty() && !responded[0]) {
            // 所有数据源均失败：不改写数据库状态，交由调用方重试
            log.warn("引用文献检索数据源均失败 referenceId={} errors={}", reference.getId(), errors.size());
            return toItem(reference, STATUS_ERROR, message);
        }

        // 检索完成但没有可靠候选：仅在原状态为 UNMATCHED 时标记 FAILED + LOW（不下载）
        String previousStatus = reference.getMatchStatus();
        if (previousStatus == null || previousStatus.isBlank() || MATCH_UNMATCHED.equals(previousStatus)) {
            MatchConfidenceEvaluator.Assessment assessment =
                    MatchConfidenceEvaluator.failed("检索完成但无可靠候选");
            reference.setMatchStatus(assessment.matchStatus());
            reference.setMatchConfidence(assessment.matchConfidence());
            reference.setUpdatedAt(LocalDateTime.now());
            reference.setUpdatedBy(userId);
            referencePaperMapper.updateById(reference);
        }
        return toItem(reference, STATUS_NO_MATCH, message);
    }

    private void applyMatch(ReferencePaper reference, AcademicWork best, String primarySource, String matchedBy,
                            Evaluation evaluation, MatchConfidenceEvaluator.Assessment assessment,
                            AcademicWork openAlexWork, AcademicWork semanticScholarWork,
                            List<String> errors, List<String> warnings,
                            String originalTitle, String originalDoi, List<String> originalAuthors,
                            Integer originalYear, String originalJournal) {
        if (best.getTitle() != null && !best.getTitle().isBlank()) {
            reference.setTitle(best.getTitle());
        }
        if (best.getAuthors() != null && !best.getAuthors().isEmpty()) {
            reference.setAuthors(JsonUtils.toJson(best.getAuthors()));
        }
        if (best.getYear() != null) {
            reference.setYear(best.getYear());
        }
        if (best.getJournal() != null && !best.getJournal().isBlank()) {
            reference.setJournal(best.getJournal());
        }
        if (best.getDoi() != null && !best.getDoi().isBlank()) {
            reference.setDoi(best.getDoi());
        }
        if (best.getAbstractText() != null && !best.getAbstractText().isBlank()) {
            reference.setAbstractText(best.getAbstractText());
        }
        if (best.getOaStatus() != null) {
            reference.setOaStatus(best.getOaStatus());
        }
        if (best.getOaUrl() != null) {
            reference.setOaUrl(best.getOaUrl());
        }
        if (best.getLandingPageUrl() != null) {
            reference.setLandingPageUrl(best.getLandingPageUrl());
        }
        if (best.getLocations() != null && !best.getLocations().isEmpty()) {
            reference.setOaLocations(JsonUtils.toJson(best.getLocations()));
        }
        String openalexId = openAlexWork != null ? openAlexWork.getExternalId() : null;
        if (openalexId != null) {
            reference.setOpenalexId(openalexId);
        }
        String semanticScholarId = semanticScholarWork != null ? semanticScholarWork.getExternalId() : null;
        if (semanticScholarId != null) {
            reference.setSemanticScholarId(semanticScholarId);
        }
        reference.setMatchStatus(assessment.matchStatus());
        reference.setMatchConfidence(assessment.matchConfidence());
        reference.setMatchSource(primarySource);
        reference.setYearPriority(com.researchos.reference.candidate.CandidateRules.yearPriority(reference.getYear()));

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("provider", primarySource);
        snapshot.put("matchedBy", matchedBy);
        snapshot.put("referenceTitle", originalTitle);
        snapshot.put("referenceDoi", originalDoi);
        snapshot.put("referenceAuthors", originalAuthors);
        snapshot.put("referenceYear", originalYear);
        snapshot.put("referenceJournal", originalJournal);
        snapshot.put("matchConfidence", assessment.matchConfidence());
        snapshot.put("matchConfidenceReason", assessment.reason());
        if (evaluation != null) {
            snapshot.put("score", evaluation.score());
            snapshot.put("titleScore", evaluation.titleScore());
            snapshot.put("authorScore", evaluation.authorScore());
            snapshot.put("yearScore", evaluation.yearScore());
            snapshot.put("journalScore", evaluation.journalScore());
            snapshot.put("reason", evaluation.reason());
        }
        snapshot.put("candidateTitle", best.getTitle());
        snapshot.put("candidateDoi", best.getDoi());
        snapshot.put("candidateYear", best.getYear());
        snapshot.put("candidateJournal", best.getJournal());
        snapshot.put("candidateAuthors", best.getAuthors());
        snapshot.put("openalexId", openalexId);
        snapshot.put("semanticScholarId", semanticScholarId);
        snapshot.put("oaStatus", best.getOaStatus());
        snapshot.put("oaUrl", best.getOaUrl());
        snapshot.put("landingPageUrl", best.getLandingPageUrl());
        if (!errors.isEmpty()) {
            snapshot.put("providerErrors", errors);
        }
        if (!warnings.isEmpty()) {
            snapshot.put("warnings", warnings);
        }
        reference.setSearchCandidate(JsonUtils.toJson(snapshot));
    }

    private ReferenceSearchItemResponse errorItem(ReferencePaper reference, String message) {
        return toItem(reference, STATUS_ERROR, message);
    }

    private ReferenceSearchItemResponse toItem(ReferencePaper reference, String status, String message) {
        return new ReferenceSearchItemResponse(
                reference.getId(), reference.getReferenceIndex(), status,
                reference.getMatchStatus(), reference.getMatchConfidence(), reference.getMatchSource(),
                reference.getTitle(), reference.getDoi(), reference.getYear(), reference.getJournal(),
                reference.getAbstractText() != null && !reference.getAbstractText().isBlank(),
                reference.getOaStatus(), reference.getOaUrl(), reference.getLandingPageUrl(),
                reference.getOpenalexId(), reference.getSemanticScholarId(), message);
    }

    // ------------------------------------------------------------------ 调用辅助

    private Optional<AcademicWork> safeCall(String provider, String action, Supplier<Optional<AcademicWork>> call,
                                            List<String> errors, boolean[] responded) {
        try {
            Optional<AcademicWork> result = call.get();
            responded[0] = true;
            return result == null ? Optional.empty() : result;
        } catch (RuntimeException ex) {
            String message = provider + " " + action + "失败：" + safeMessage(ex);
            errors.add(message);
            log.warn("{} 引用文献检索 provider={} action={} error={}", provider, provider, action, safeMessage(ex));
            return Optional.empty();
        }
    }

    private List<AcademicWork> safeSearch(String provider, String action, Supplier<List<AcademicWork>> call,
                                          List<String> errors, boolean[] responded) {
        try {
            List<AcademicWork> result = call.get();
            responded[0] = true;
            return result == null ? List.of() : result;
        } catch (RuntimeException ex) {
            String message = provider + " " + action + "失败：" + safeMessage(ex);
            errors.add(message);
            log.warn("引用文献检索 provider={} action={} error={}", provider, action, safeMessage(ex));
            return List.of();
        }
    }

    private String safeMessage(Throwable throwable) {
        if (throwable == null) {
            return "未知错误";
        }
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
    }

    private String joinMessages(List<String> errors, List<String> warnings) {
        List<String> parts = new ArrayList<>();
        parts.addAll(errors);
        parts.addAll(warnings);
        if (parts.isEmpty()) {
            return null;
        }
        String joined = String.join("；", parts);
        return joined.length() > 500 ? joined.substring(0, 500) + "…" : joined;
    }

    private List<String> toStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            String[] values = JsonUtils.fromJson(json, String[].class);
            return values == null ? List.of() : Arrays.asList(values);
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

    private static final class NamedThreadFactory implements java.util.concurrent.ThreadFactory {
        private final AtomicInteger counter = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "reference-search-" + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        }
    }
}
