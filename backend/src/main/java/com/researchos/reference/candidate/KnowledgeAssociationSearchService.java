package com.researchos.reference.candidate;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.crosspaper.CrossPaperTextNormalizer;
import com.researchos.crosspaper.CrossPaperTextNormalizer.VariantInfo;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.dto.KnowledgeAssociationSearchResponse;
import com.researchos.reference.dto.KnowledgeAssociationSearchResponse.AnchorSummary;
import com.researchos.reference.mapper.ReferencePaperMapper;
import com.researchos.reference.search.AcademicModels.AcademicWork;
import com.researchos.reference.search.AcademicSearchProperties;
import com.researchos.reference.search.OpenAlexClient;
import com.researchos.reference.search.SemanticScholarClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 基于核心论文正式知识节点的跨论文关联检索（A/B/C/D 多路检索）。
 *
 * 检索只负责从外部学术数据源发现候选论文并写入既有候选表，不做最终关联确认：
 * - A 相同具体知识实体：使用知识节点原始名称/规范名/英文名/缩写检索；
 * - B 同一知识体系成员：使用节点上位体系或去版本基础名检索；
 * - C 版本/改进/变体：围绕基础方法生成改进、扩展、变体、优化检索表达；
 * - D 相同研究问题其他技术路线：根据正式图谱研究问题/动机节点检索（补充）。
 * 引用文献提取、向后追踪、PDF 解析、图谱生成与既有跨论文阅读链路保持不变。
 */
@Service
public class KnowledgeAssociationSearchService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeAssociationSearchService.class);
    private static final int MAX_WARNINGS = 8;

    private final PaperService paperService;
    private final KnowledgeAnchorService anchorService;
    private final ReferencePaperMapper referencePaperMapper;
    private final OpenAlexClient openAlexClient;
    private final SemanticScholarClient semanticScholarClient;
    private final AcademicSearchProperties properties;
    private final AuditService auditService;

    public KnowledgeAssociationSearchService(PaperService paperService,
                                             KnowledgeAnchorService anchorService,
                                             ReferencePaperMapper referencePaperMapper,
                                             OpenAlexClient openAlexClient,
                                             SemanticScholarClient semanticScholarClient,
                                             AcademicSearchProperties properties,
                                             AuditService auditService) {
        this.paperService = paperService;
        this.anchorService = anchorService;
        this.referencePaperMapper = referencePaperMapper;
        this.openAlexClient = openAlexClient;
        this.semanticScholarClient = semanticScholarClient;
        this.properties = properties;
        this.auditService = auditService;
    }

    public KnowledgeAssociationSearchResponse search(Long projectId, Long corePaperId, List<Long> nodeIds,
                                                     Long userId, String roleCode) {
        Paper corePaper = paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        List<KnowledgeAnchor> anchors = anchorService.extractAnchors(projectId, corePaperId, nodeIds);
        if (anchors.isEmpty()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "核心论文尚无审核通过的正式知识图谱（或所选节点不是可检索的方法/模型/理论类知识），无法基于知识节点检索");
        }
        String researchProblem = anchorService.resolveResearchProblem(projectId, corePaperId, corePaper);
        List<SearchQuery> queries = buildQueries(anchors, researchProblem);
        if (queries.isEmpty()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "当前正式图谱知识节点缺少可用检索名称，无法执行知识节点检索");
        }

        List<String> warnings = new ArrayList<>();
        Map<String, AcademicWork> worksByKey = new LinkedHashMap<>();
        int openAlexCalls = 0;
        int semanticCalls = 0;
        int perQuery = Math.max(1, Math.min(properties.getKnowledgePerQuery(), 20));

        for (SearchQuery query : queries) {
            openAlexCalls++;
            try {
                List<AcademicWork> works = openAlexClient.searchByTitle(query.query(), perQuery);
                collectWorks(works, worksByKey);
            } catch (RuntimeException ex) {
                addWarning(warnings, "OpenAlex 检索失败（" + query.route() + "：" + query.anchorTitle() + "）："
                        + safeMessage(ex));
            }
            // Semantic Scholar 作为补充来源，仅用于 A/D 类且最多 3 次，避免匿名池限流拖慢整体检索
            if (semanticCalls < 3 && ("A".equals(query.route()) || "D".equals(query.route()))) {
                semanticCalls++;
                try {
                    List<AcademicWork> works = semanticScholarClient.search(query.query(), Math.min(perQuery, 8));
                    collectWorks(works, worksByKey);
                } catch (RuntimeException ex) {
                    addWarning(warnings, "Semantic Scholar 补充检索失败： " + safeMessage(ex));
                }
            }
        }

        Map<String, ReferencePaper> existingByKey = loadExisting(projectId, corePaperId);
        Set<String> seenKeys = new LinkedHashSet<>();
        int created = 0;
        int updated = 0;
        int skipped = 0;
        String coreDoi = CandidateRules.normalizeDoi(corePaper.getDoi());
        String coreTitleKey = CandidateRules.normalizeTitle(corePaper.getTitle());

        for (AcademicWork work : worksByKey.values()) {
            String title = trimToNull(work.getTitle());
            String doi = CandidateRules.normalizeDoi(work.getDoi());
            if (title == null && doi == null) {
                skipped++;
                continue;
            }
            if ((coreDoi != null && coreDoi.equals(doi))
                    || (title != null && coreTitleKey != null
                    && coreTitleKey.equals(CandidateRules.normalizeTitle(title)))) {
                skipped++;
                continue;
            }
            String key = associationKey(doi, title);
            if (key == null || !seenKeys.add(key)) {
                skipped++;
                continue;
            }
            ReferencePaper existing = lookupExisting(existingByKey, doi, title);
            if (existing != null) {
                if (CandidateRules.INCLUDED_YES.equals(existing.getIncludedStatus())) {
                    skipped++;
                    continue;
                }
                if (applyMetadata(existing, work, doi, title) > 0) {
                    referencePaperMapper.updateById(existing);
                    updated++;
                } else {
                    skipped++;
                }
                continue;
            }
            ReferencePaper entity = new ReferencePaper();
            entity.setProjectId(projectId);
            entity.setCorePaperId(corePaperId);
            entity.setSourceType(CandidateRules.SOURCE_KNOWLEDGE);
            entity.setReferenceIndex(null);
            applyMetadata(entity, work, doi, title);
            entity.setMatchStatus("MATCHED");
            entity.setMatchConfidence("HIGH");
            entity.setMatchSource(work.getSource() == null ? OpenAlexClient.PROVIDER : work.getSource());
            entity.setDownloadStatus("PENDING");
            entity.setIncludedStatus(CandidateRules.INCLUDED_NO);
            entity.setCitationContext("[]");
            entity.setCreatedBy(userId);
            entity.setUpdatedBy(userId);
            entity.setDeleted(0L);
            referencePaperMapper.insert(entity);
            existingByKey.put(key, entity);
            if (title != null) {
                existingByKey.putIfAbsent(titleKey(title), entity);
            }
            created++;
        }

        List<AnchorSummary> anchorSummaries = anchors.stream()
                .map(anchor -> new AnchorSummary(anchor.nodeId(), anchor.displayName(),
                        anchor.knowledgeType(), anchor.englishName(), anchor.aliases(), anchor.priority()))
                .toList();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("corePaperId", corePaperId);
        detail.put("anchorCount", anchors.size());
        detail.put("queryCount", queries.size());
        detail.put("fetchedCount", worksByKey.size());
        detail.put("createdCount", created);
        detail.put("updatedCount", updated);
        detail.put("skippedCount", skipped);
        detail.put("openAlexCalls", openAlexCalls);
        detail.put("semanticScholarCalls", semanticCalls);
        if (!warnings.isEmpty()) {
            detail.put("warnings", warnings);
        }
        auditService.record(userId, "REFERENCE_KNOWLEDGE_SEARCH", "PAPER", corePaperId, detail);
        log.info("知识节点关联检索完成 projectId={} corePaperId={} anchors={} queries={} fetched={} created={} updated={} skipped={} warnings={}",
                projectId, corePaperId, anchors.size(), queries.size(), worksByKey.size(),
                created, updated, skipped, warnings.size());
        String message = created == 0 && updated == 0
                ? "已围绕知识节点执行多路检索，未发现新的候选论文"
                : "已围绕知识节点执行多路检索，请继续执行「AI 精筛」判定 A/B/C/D 关联类型与评分";
        return new KnowledgeAssociationSearchResponse(projectId, corePaperId, anchorSummaries,
                queries.size(), worksByKey.size(), created, updated, skipped,
                warnings.size() > MAX_WARNINGS ? warnings.subList(0, MAX_WARNINGS) : warnings, message);
    }

    // ------------------------------------------------------------------ 多路查询生成

    private List<SearchQuery> buildQueries(List<KnowledgeAnchor> anchors, String researchProblem) {
        int maxQueries = Math.max(1, Math.min(properties.getKnowledgeMaxQueries(), 30));
        List<SearchQuery> queries = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        // A：相同具体知识实体（核心主检索）
        for (KnowledgeAnchor anchor : anchors) {
            String term = anchor.searchTerm();
            addQuery(queries, seen, "A", anchor, term, maxQueries);
            if (!isBlank(anchor.englishName()) && anchor.title() != null
                    && !anchor.title().equalsIgnoreCase(anchor.englishName())
                    && containsChinese(anchor.title())) {
                addQuery(queries, seen, "A", anchor, anchor.title(), maxQueries);
            }
        }

        // B：同一知识体系成员（优先使用正式图谱中的上级体系/节点，其次使用版本基础名）
        for (KnowledgeAnchor anchor : anchors) {
            if (anchor.priority() > 2) {
                continue;
            }
            String family = trimToNull(anchor.parentTitle());
            String term = anchor.searchTerm();
            if (family == null) {
                VariantInfo variant = CrossPaperTextNormalizer.parseVariant(term);
                if (variant.hasVariant()) {
                    family = trimToNull(variant.baseName());
                }
            }
            if (family == null) {
                family = inferEnglishFamily(term);
            }
            if (family == null || family.equalsIgnoreCase(anchor.displayName())
                    || family.equalsIgnoreCase(term)) {
                continue;
            }
            String query = family + (containsChinese(family) ? " 方法" : " method");
            addQuery(queries, seen, "B", anchor, query, maxQueries);
        }

        // C：版本/改进/变体（围绕核心方法及关键模块生成动态表达）
        for (KnowledgeAnchor anchor : anchors) {
            if (anchor.priority() > 3) {
                continue;
            }
            String term = anchor.searchTerm();
            VariantInfo variant = CrossPaperTextNormalizer.parseVariant(term);
            String base = variant.hasVariant() ? trimToNull(variant.baseName()) : trimToNull(term);
            if (base == null) {
                continue;
            }
            String query = containsChinese(base)
                    ? base + " 改进 扩展 变体 优化"
                    : base + " improved variant extension optimization";
            addQuery(queries, seen, "C", anchor, query, maxQueries);
        }

        // D：相同研究问题下的其他技术路线（补充）
        if (!isBlank(researchProblem)) {
            String problem = researchProblem.trim();
            if (problem.length() > 240) {
                problem = problem.substring(0, 240);
            }
            KnowledgeAnchor primary = anchors.get(0);
            String query = problem + (containsChinese(problem) ? " 方法 技术路线" : " method approach");
            addQuery(queries, seen, "D", primary, query, maxQueries);
        }
        return queries;
    }

    /**
     * 正式图谱没有显式上位体系时，仅对英文多词方法名做保守的体系词推断：
     * 取末尾两词作为技术体系（如 Decoupled Contrastive Learning -> Contrastive Learning），
     * 并过滤过宽泛的学科/通用词，避免退化成“深度学习/机器学习”式主题检索。
     */
    private String inferEnglishFamily(String term) {
        if (term == null || containsChinese(term)) {
            return null;
        }
        String cleaned = term.replaceAll("[^A-Za-z0-9\\-\\s]", " ").replaceAll("\\s+", " ").trim();
        String[] words = cleaned.split(" ");
        if (words.length < 3) {
            return null;
        }
        String family = (words[words.length - 2] + " " + words[words.length - 1]).trim();
        String lower = family.toLowerCase(Locale.ROOT);
        Set<String> tooBroad = Set.of(
                "deep learning", "machine learning", "neural network", "neural networks",
                "artificial intelligence", "computer vision", "data mining", "pattern recognition",
                "learning method", "learning methods", "learning algorithm", "learning algorithms");
        if (tooBroad.contains(lower) || family.length() < 6) {
            return null;
        }
        return family;
    }

    private void addQuery(List<SearchQuery> queries, Set<String> seen, String route,
                          KnowledgeAnchor anchor, String rawQuery, int maxQueries) {
        if (queries.size() >= maxQueries) {
            return;
        }
        String query = trimToNull(rawQuery);
        if (query == null || query.length() < 2) {
            return;
        }
        String key = route + "|" + CrossPaperTextNormalizer.normalizeKey(query);
        if (!seen.add(key)) {
            return;
        }
        queries.add(new SearchQuery(route, anchor.nodeId(), anchor.displayName(), query));
    }

    // ------------------------------------------------------------------ 候选合并与落库

    private void collectWorks(List<AcademicWork> works, Map<String, AcademicWork> worksByKey) {
        if (works == null) {
            return;
        }
        for (AcademicWork work : works) {
            if (work == null) {
                continue;
            }
            String key = associationKey(work.getDoi(), work.getTitle());
            if (key == null) {
                continue;
            }
            AcademicWork existing = worksByKey.get(key);
            if (existing == null) {
                worksByKey.put(key, work);
            } else {
                existing.supplement(work);
            }
        }
    }

    private Map<String, ReferencePaper> loadExisting(Long projectId, Long corePaperId) {
        List<ReferencePaper> rows = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getDeleted, 0L)
                .orderByAsc(ReferencePaper::getId));
        Map<String, ReferencePaper> map = new LinkedHashMap<>();
        if (rows != null) {
            for (ReferencePaper row : rows) {
                String key = associationKey(row.getDoi(), row.getTitle());
                if (key != null) {
                    map.putIfAbsent(key, row);
                }
                if (row.getTitle() != null && !row.getTitle().isBlank()) {
                    map.putIfAbsent(titleKey(row.getTitle()), row);
                }
            }
        }
        return map;
    }

    private ReferencePaper lookupExisting(Map<String, ReferencePaper> existingByKey, String doi, String title) {
        String key = associationKey(doi, title);
        ReferencePaper found = key == null ? null : existingByKey.get(key);
        if (found == null && title != null) {
            found = existingByKey.get(titleKey(title));
        }
        return found;
    }

    private String associationKey(String doi, String title) {
        String normDoi = CandidateRules.normalizeDoi(doi);
        if (normDoi != null) {
            return "doi:" + normDoi;
        }
        String normTitle = CandidateRules.normalizeTitle(title);
        return normTitle == null ? null : titleKey(title);
    }

    private String titleKey(String title) {
        String normTitle = CandidateRules.normalizeTitle(title);
        return normTitle == null ? null : "title:" + normTitle;
    }

    private int applyMetadata(ReferencePaper entity, AcademicWork work, String doi, String title) {
        int changed = 0;
        changed += assign(entity.getTitle(), title, entity::setTitle);
        changed += assign(entity.getDoi(), doi, entity::setDoi);
        changed += assign(entity.getYear(), work.getYear(), entity::setYear);
        changed += assign(entity.getJournal(), trimToNull(work.getJournal()), entity::setJournal);
        changed += assign(entity.getAbstractText(), trimToNull(work.getAbstractText()), entity::setAbstractText);
        if (work.getAuthors() != null && !work.getAuthors().isEmpty()) {
            String authorsJson = JsonUtils.toJson(work.getAuthors());
            if (!Objects.equals(entity.getAuthors(), authorsJson)) {
                entity.setAuthors(authorsJson);
                changed++;
            }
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
        String externalId = trimToNull(work.getExternalId());
        if (OpenAlexClient.PROVIDER.equalsIgnoreCase(work.getSource())) {
            changed += assign(entity.getOpenalexId(), externalId, entity::setOpenalexId);
        } else if (SemanticScholarClient.PROVIDER.equalsIgnoreCase(work.getSource())) {
            changed += assign(entity.getSemanticScholarId(), externalId, entity::setSemanticScholarId);
        }
        changed += assign(entity.getExternalId(), externalId, entity::setExternalId);
        String yearPriority = CandidateRules.yearPriority(work.getYear());
        if (!Objects.equals(entity.getYearPriority(), yearPriority)) {
            entity.setYearPriority(yearPriority);
            changed++;
        }
        if (entity.getSourceType() == null) {
            entity.setSourceType(CandidateRules.SOURCE_KNOWLEDGE);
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

    private void addWarning(List<String> warnings, String message) {
        if (warnings.size() < MAX_WARNINGS && message != null && !message.isBlank()) {
            warnings.add(message);
        }
    }

    private boolean containsChinese(String text) {
        if (text == null) {
            return false;
        }
        return text.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String safeMessage(Throwable throwable) {
        if (throwable == null) {
            return "未知错误";
        }
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
    }

    private record SearchQuery(String route, Long anchorNodeId, String anchorTitle, String query) {
    }
}
