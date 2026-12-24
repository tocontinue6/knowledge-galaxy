package com.researchos.reference.candidate;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.dto.ReferenceCitingSearchResponse;
import com.researchos.reference.mapper.ReferencePaperMapper;
import com.researchos.reference.search.AcademicHttpClient;
import com.researchos.reference.search.AcademicModels.AcademicWork;
import com.researchos.reference.search.CandidateMatcher;
import com.researchos.reference.search.OpenAlexClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 向后追踪（第 1 步）：通过 OpenAlex cited_by（filter=cites）分页拉取引用核心论文的后续文献，
 * 复用 AcademicHttpClient 的限流/缓存/重试，解析为统一候选并写入 biz_reference_paper（source_type=CITING）。
 *
 * 程序初筛：过滤无标题且无 DOI 的无效记录、与核心论文自身相同的记录、同一批次内重复记录，
 * 并按发表年份写入年份优先级（近 3 年 / 近 5 年 / 5 年以上降级保留）。
 * 已存在的向后追踪候选只更新元数据，不覆盖用户已确认纳入状态与下载状态。
 */
@Service
public class CitingPaperService {

    private static final Logger log = LoggerFactory.getLogger(CitingPaperService.class);
    private static final int PER_PAGE = 50;
    private static final int MAX_PAGES = 5;

    private final PaperService paperService;
    private final OpenAlexClient openAlexClient;
    private final CandidateMatcher candidateMatcher;
    private final ReferencePaperMapper referencePaperMapper;
    private final AuditService auditService;

    public CitingPaperService(PaperService paperService, OpenAlexClient openAlexClient,
                              CandidateMatcher candidateMatcher, ReferencePaperMapper referencePaperMapper,
                              AuditService auditService) {
        this.paperService = paperService;
        this.openAlexClient = openAlexClient;
        this.candidateMatcher = candidateMatcher;
        this.referencePaperMapper = referencePaperMapper;
        this.auditService = auditService;
    }

    public ReferenceCitingSearchResponse searchCiting(Long projectId, Long corePaperId, Long userId, String roleCode) {
        Paper corePaper = paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        CoreWorkResolution resolution = resolveCoreWork(corePaper);
        AcademicWork coreWork = resolution.work();
        if (coreWork == null || coreWork.getExternalId() == null || coreWork.getExternalId().isBlank()) {
            CitingFailure failure = resolution.failure() == null
                    ? CitingFailure.OPENALEX_NOT_FOUND : resolution.failure();
            log.warn("向后追踪核心论文定位失败 projectId={} corePaperId={} status={} error={}",
                    projectId, corePaperId, failure.name(), providerErrorSummary(resolution.error()));
            return new ReferenceCitingSearchResponse(projectId, corePaperId, 0, 0, 0, 0,
                    failure.name(), failure.getMessage());
        }
        String coreOpenAlexId = coreWork.getExternalId();
        String coreDoi = CandidateRules.normalizeDoi(corePaper.getDoi());
        String coreTitleKey = CandidateRules.normalizeTitle(corePaper.getTitle());

        List<AcademicWork> fetched = new ArrayList<>();
        String cursor = null;
        int totalReported = 0;
        try {
            for (int page = 1; page <= MAX_PAGES; page++) {
                OpenAlexClient.CitingPage result = openAlexClient.findCitingWorks(coreOpenAlexId, cursor, PER_PAGE);
                if (page == 1) {
                    totalReported = result.totalCount();
                }
                if (result.works().isEmpty()) {
                    break;
                }
                fetched.addAll(result.works());
                cursor = result.nextCursor();
                if (cursor == null || cursor.isBlank()) {
                    break;
                }
            }
        } catch (AcademicHttpClient.ProviderException ex) {
            CitingFailure failure = mapProviderFailure(ex);
            log.warn("向后追踪获取被引文献失败 projectId={} corePaperId={} status={} error={}",
                    projectId, corePaperId, failure.name(), providerErrorSummary(ex));
            return new ReferenceCitingSearchResponse(projectId, corePaperId, 0, 0, 0, 0,
                    failure.name(), failure.getMessage());
        } catch (RuntimeException ex) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "向后追踪失败：" + safeMessage(ex));
        }

        Map<String, ReferencePaper> existingByKey = loadExistingCiting(projectId, corePaperId);
        Set<String> seenKeys = new LinkedHashSet<>();
        int created = 0;
        int updated = 0;
        int skipped = 0;

        for (AcademicWork work : fetched) {
            String title = trimToNull(work.getTitle());
            String doi = CandidateRules.normalizeDoi(work.getDoi());
            // 程序初筛：无标题且无 DOI 视为无效记录
            if (title == null && doi == null) {
                skipped++;
                continue;
            }
            // 排除核心论文自身
            if ((coreDoi != null && coreDoi.equals(doi))
                    || (title != null && coreTitleKey != null
                    && coreTitleKey.equals(CandidateRules.normalizeTitle(title)))) {
                skipped++;
                continue;
            }
            String key = CandidateRules.dedupeKey(doi, title, work.getYear());
            if (key == null || !seenKeys.add(key)) {
                skipped++;
                continue;
            }
            ReferencePaper existing = existingByKey.get(key);
            if (existing != null) {
                if (applyMetadata(existing, work, doi, title) > 0) {
                    referencePaperMapper.updateById(existing);
                    updated++;
                } else {
                    skipped++;
                }
            } else {
                ReferencePaper entity = new ReferencePaper();
                entity.setProjectId(projectId);
                entity.setCorePaperId(corePaperId);
                entity.setSourceType(CandidateRules.SOURCE_CITING);
                entity.setReferenceIndex(null);
                applyMetadata(entity, work, doi, title);
                entity.setMatchStatus("MATCHED");
                entity.setMatchConfidence("HIGH");
                entity.setMatchSource(OpenAlexClient.PROVIDER);
                entity.setDownloadStatus("PENDING");
                entity.setIncludedStatus(CandidateRules.INCLUDED_NO);
                entity.setCreatedBy(userId);
                entity.setUpdatedBy(userId);
                entity.setDeleted(0L);
                referencePaperMapper.insert(entity);
                existingByKey.put(key, entity);
                created++;
            }
        }

        int fetchedCount = fetched.size();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("corePaperId", corePaperId);
        detail.put("openAlexId", coreOpenAlexId);
        detail.put("reportedTotal", totalReported);
        detail.put("fetchedCount", fetchedCount);
        detail.put("createdCount", created);
        detail.put("updatedCount", updated);
        detail.put("skippedCount", skipped);
        auditService.record(userId, "REFERENCE_CITING_SEARCH", "PAPER", corePaperId, detail);
        log.info("向后追踪完成 projectId={} corePaperId={} openAlexId={} fetched={} created={} updated={} skipped={}",
                projectId, corePaperId, coreOpenAlexId, fetchedCount, created, updated, skipped);
        return new ReferenceCitingSearchResponse(projectId, corePaperId, fetchedCount, created, updated, skipped,
                CitingFailure.SUCCESS.name(), null);
    }

    /**
     * 定位核心论文在 OpenAlex 的记录：有 DOI 优先 DOI，无 DOI 或 DOI 未命中时按标题检索并结合作者/年份/期刊校验。
     * 明确区分限流、网络异常、服务异常、元数据不足、未找到与匹配歧义。
     */
    private CoreWorkResolution resolveCoreWork(Paper paper) {
        String doi = CandidateRules.normalizeDoi(paper.getDoi());
        String title = trimToNull(paper.getTitle());
        if (doi == null && title == null) {
            return CoreWorkResolution.failure(CitingFailure.OPENALEX_METADATA_INSUFFICIENT, null);
        }
        AcademicHttpClient.ProviderException lastFailure = null;
        if (doi != null) {
            try {
                var found = openAlexClient.findByDoi(doi);
                if (found.isPresent()) {
                    return CoreWorkResolution.success(found.get());
                }
            } catch (AcademicHttpClient.ProviderException ex) {
                log.warn("OpenAlex DOI 定位核心论文失败 paperId={} failure={} error={}",
                        paper.getId(), ex.getFailureType(), ex.getMessage());
                if (ex.getFailureType() == AcademicHttpClient.FailureType.RATE_LIMIT) {
                    // 已触发限流时不再发起标题搜索，避免进一步加重限流
                    return CoreWorkResolution.failure(CitingFailure.OPENALEX_RATE_LIMIT, ex);
                }
                lastFailure = ex;
            } catch (RuntimeException ex) {
                log.warn("OpenAlex DOI 定位核心论文异常 paperId={} error={}", paper.getId(), safeMessage(ex));
                lastFailure = new AcademicHttpClient.ProviderException(OpenAlexClient.PROVIDER,
                        AcademicHttpClient.FailureType.UNKNOWN, 0, safeMessage(ex), ex);
            }
        }
        if (title == null) {
            if (lastFailure != null) {
                return CoreWorkResolution.failure(mapProviderFailure(lastFailure), lastFailure);
            }
            return CoreWorkResolution.failure(CitingFailure.OPENALEX_NOT_FOUND, null);
        }
        try {
            List<AcademicWork> candidates = openAlexClient.searchByTitle(title, 5);
            CandidateMatcher.Resolution resolution = candidateMatcher.resolveBest(title,
                    toStringList(paper.getAuthors()), paper.getPublicationYear(), paper.getJournal(), candidates);
            if (resolution.outcome() == CandidateMatcher.ResolutionOutcome.MATCHED) {
                return CoreWorkResolution.success(resolution.best().work());
            }
            if (resolution.outcome() == CandidateMatcher.ResolutionOutcome.AMBIGUOUS) {
                log.warn("OpenAlex 标题定位核心论文存在匹配歧义 paperId={} acceptedCandidates={}",
                        paper.getId(), resolution.accepted().size());
                return CoreWorkResolution.failure(CitingFailure.OPENALEX_MATCH_AMBIGUOUS, null);
            }
            return CoreWorkResolution.failure(CitingFailure.OPENALEX_NOT_FOUND, null);
        } catch (AcademicHttpClient.ProviderException ex) {
            log.warn("OpenAlex 标题定位核心论文失败 paperId={} failure={} error={}",
                    paper.getId(), ex.getFailureType(), ex.getMessage());
            return CoreWorkResolution.failure(mapProviderFailure(ex), ex);
        } catch (RuntimeException ex) {
            log.warn("OpenAlex 标题定位核心论文异常 paperId={} error={}", paper.getId(), safeMessage(ex));
            return CoreWorkResolution.failure(CitingFailure.OPENALEX_UNKNOWN_ERROR,
                    new AcademicHttpClient.ProviderException(OpenAlexClient.PROVIDER,
                            AcademicHttpClient.FailureType.UNKNOWN, 0, safeMessage(ex), ex));
        }
    }

    private CitingFailure mapProviderFailure(AcademicHttpClient.ProviderException ex) {
        if (ex == null || ex.getFailureType() == null) {
            return CitingFailure.OPENALEX_UNKNOWN_ERROR;
        }
        return switch (ex.getFailureType()) {
            case RATE_LIMIT -> CitingFailure.OPENALEX_RATE_LIMIT;
            case NETWORK_ERROR, INTERRUPTED -> CitingFailure.OPENALEX_NETWORK_ERROR;
            case SERVER_ERROR, INVALID_RESPONSE -> CitingFailure.OPENALEX_SERVER_ERROR;
            case CLIENT_ERROR, UNKNOWN -> CitingFailure.OPENALEX_UNKNOWN_ERROR;
        };
    }

    private String providerErrorSummary(AcademicHttpClient.ProviderException ex) {
        if (ex == null) {
            return "none";
        }
        String cause = ex.getCause() == null ? "" : ", cause=" + ex.getCause().getClass().getSimpleName();
        return "failure=" + ex.getFailureType() + ", status=" + ex.getStatusCode()
                + ", message=" + ex.getMessage() + cause;
    }

    /** 向后追踪业务状态与用户可读提示，避免将限流/网络异常伪装成元数据缺失。 */
    private enum CitingFailure {
        SUCCESS(null),
        OPENALEX_RATE_LIMIT("OpenAlex 请求受到限流，请稍后重试"),
        OPENALEX_NOT_FOUND("未找到与当前核心论文可靠匹配的 OpenAlex 记录"),
        OPENALEX_NETWORK_ERROR("暂时无法连接 OpenAlex，请检查网络后重试"),
        OPENALEX_SERVER_ERROR("OpenAlex 服务暂时不可用，请稍后重试"),
        OPENALEX_METADATA_INSUFFICIENT("论文缺少 DOI 和标题，无法定位 OpenAlex 记录"),
        OPENALEX_MATCH_AMBIGUOUS("找到多个相似论文，无法确认当前论文对应的 OpenAlex 记录"),
        OPENALEX_UNKNOWN_ERROR("定位 OpenAlex 记录失败，请稍后重试");

        private final String message;

        CitingFailure(String message) {
            this.message = message;
        }

        private String getMessage() {
            return message;
        }
    }

    private record CoreWorkResolution(AcademicWork work, CitingFailure failure,
                                      AcademicHttpClient.ProviderException error) {
        private static CoreWorkResolution success(AcademicWork work) {
            return new CoreWorkResolution(work, null, null);
        }

        private static CoreWorkResolution failure(CitingFailure failure,
                                                  AcademicHttpClient.ProviderException error) {
            return new CoreWorkResolution(null, failure, error);
        }
    }

    private Map<String, ReferencePaper> loadExistingCiting(Long projectId, Long corePaperId) {
        List<ReferencePaper> rows = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getSourceType, CandidateRules.SOURCE_CITING)
                .eq(ReferencePaper::getDeleted, 0L)
                .orderByAsc(ReferencePaper::getId));
        Map<String, ReferencePaper> map = new LinkedHashMap<>();
        if (rows != null) {
            for (ReferencePaper row : rows) {
                String key = CandidateRules.dedupeKey(row.getDoi(), row.getTitle(), row.getYear());
                if (key != null) {
                    map.putIfAbsent(key, row);
                }
            }
        }
        return map;
    }

    /** 写入/更新候选元数据，返回发生变化的字段数。 */
    private int applyMetadata(ReferencePaper entity, AcademicWork work, String doi, String title) {
        int changed = 0;
        changed += assign(entity.getTitle(), title, entity::setTitle);
        changed += assign(entity.getDoi(), doi, entity::setDoi);
        changed += assign(entity.getYear(), work.getYear(), entity::setYear);
        changed += assign(entity.getJournal(), trimToNull(work.getJournal()), entity::setJournal);
        changed += assign(entity.getAbstractText(), trimToNull(work.getAbstractText()), entity::setAbstractText);
        String authorsJson = work.getAuthors() == null || work.getAuthors().isEmpty()
                ? entity.getAuthors() : JsonUtils.toJson(work.getAuthors());
        if (authorsJson != null && !Objects.equals(entity.getAuthors(), authorsJson)) {
            entity.setAuthors(authorsJson);
            changed++;
        }
        changed += assign(entity.getOaStatus(), trimToNull(work.getOaStatus()), entity::setOaStatus);
        changed += assign(entity.getOaUrl(), trimToNull(work.getOaUrl()), entity::setOaUrl);
        changed += assign(entity.getLandingPageUrl(), trimToNull(work.getLandingPageUrl()), entity::setLandingPageUrl);
        if (work.getLocations() != null && !work.getLocations().isEmpty()) {
            String locationsJson = JsonUtils.toJson(work.getLocations());
            if (!Objects.equals(entity.getOaLocations(), locationsJson)) {
                entity.setOaLocations(locationsJson);
                changed++;
            }
        }
        String openalexId = trimToNull(work.getExternalId());
        changed += assign(entity.getOpenalexId(), openalexId, entity::setOpenalexId);
        changed += assign(entity.getExternalId(), openalexId, entity::setExternalId);
        String yearPriority = CandidateRules.yearPriority(work.getYear());
        if (!Objects.equals(entity.getYearPriority(), yearPriority)) {
            entity.setYearPriority(yearPriority);
            changed++;
        }
        if (entity.getSourceType() == null) {
            entity.setSourceType(CandidateRules.SOURCE_CITING);
            changed++;
        }
        return changed;
    }

    private <T> int assign(T current, T next, java.util.function.Consumer<T> setter) {
        if (next == null || Objects.equals(current, next)) {
            return 0;
        }
        setter.accept(next);
        return 1;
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

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String safeMessage(Throwable throwable) {
        String message = throwable == null ? null : throwable.getMessage();
        return message == null || message.isBlank() ? "未知错误" : message;
    }
}
