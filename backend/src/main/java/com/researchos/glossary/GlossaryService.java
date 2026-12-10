package com.researchos.glossary;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.glossary.dto.GlossaryCorrectionRequest;
import com.researchos.glossary.dto.GlossaryHitResponse;
import com.researchos.glossary.dto.GlossaryRequest;
import com.researchos.glossary.dto.GlossaryResponse;
import com.researchos.glossary.mapper.GlossaryTermMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.project.ProjectAccessGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 项目术语表用例：CRUD、归一判重、命中重述与人工纠正回写。
 * 判重与命中都是纯文本规则，不依赖模型；模型只负责按重述后的表述作答。
 */
@Service
public class GlossaryService {

    private static final Set<String> STATUSES = Set.of("CANDIDATE", "CONFIRMED", "DEPRECATED");
    /** 疑似缩写：2-6 位大写字母/数字，前后不接字母数字，避免误命中英文单词 */
    private static final Pattern ABBREVIATION =
            Pattern.compile("(?<![A-Za-z0-9])[A-Z][A-Z0-9]{1,5}(?![A-Za-z0-9])");
    private static final int MAX_INLINE_DEFINITION = 60;
    private static final int MAX_HITS = 12;
    private static final int MAX_ABBREVIATIONS = 8;

    public static final Restatement EMPTY_RESTATEMENT =
            new Restatement("", "", List.of(), List.of(), "");

    private final GlossaryTermMapper mapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperMapper paperMapper;
    private final ProjectAccessGuard accessGuard;
    private final AuditService auditService;

    public GlossaryService(GlossaryTermMapper mapper, ProjectPaperMapper projectPaperMapper,
                           PaperMapper paperMapper, ProjectAccessGuard accessGuard,
                           AuditService auditService) {
        this.mapper = mapper;
        this.projectPaperMapper = projectPaperMapper;
        this.paperMapper = paperMapper;
        this.accessGuard = accessGuard;
        this.auditService = auditService;
    }

    public List<GlossaryResponse> list(Long projectId, Long userId, String roleCode,
                                       String keyword, String status) {
        accessGuard.require(projectId, userId, roleCode);
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        List<GlossaryTerm> rows = mapper.selectList(new LambdaQueryWrapper<GlossaryTerm>()
                .eq(GlossaryTerm::getProjectId, projectId)
                .eq(GlossaryTerm::getDeleted, 0L)
                .eq(status != null && !status.isBlank(), GlossaryTerm::getStatus, status)
                .and(!normalizedKeyword.isEmpty(), wrapper -> wrapper
                        .like(GlossaryTerm::getTerm, normalizedKeyword)
                        .or().like(GlossaryTerm::getDefinition, normalizedKeyword))
                .orderByAsc(GlossaryTerm::getStatus)
                .orderByDesc(GlossaryTerm::getUpdatedAt));
        Map<Long, String> titles = paperTitles(rows.stream()
                .map(GlossaryTerm::getSourcePaperId).filter(java.util.Objects::nonNull).toList());
        return rows.stream().map(row -> toResponse(row,
                row.getSourcePaperId() == null ? null : titles.get(row.getSourcePaperId()))).toList();
    }

    @Transactional
    public GlossaryResponse create(Long projectId, Long userId, String roleCode,
                                   GlossaryRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        String term = requireText(request.term(), "术语不能为空");
        List<String> aliases = cleanAliases(request.aliases());
        validateStatus(request.status());
        validateSourcePaper(projectId, request.sourcePaperId());
        ensureNoConflict(projectId, null, term, aliases);

        GlossaryTerm row = new GlossaryTerm();
        row.setProjectId(projectId);
        row.setTerm(term);
        row.setAliases(toAliasesJson(aliases));
        row.setDefinition(trimToNull(request.definition()));
        row.setDomain(trimToNull(request.domain()));
        row.setStatus(request.status() == null || request.status().isBlank()
                ? "CANDIDATE" : request.status().trim().toUpperCase(Locale.ROOT));
        row.setSourcePaperId(request.sourcePaperId());
        row.setCreatedBy(userId);
        row.setUpdatedBy(userId);
        row.setVersion(0);
        row.setDeleted(0L);
        mapper.insert(row);
        auditService.record(userId, "GLOSSARY_CREATE", "PROJECT_GLOSSARY", row.getId(),
                Map.of("projectId", projectId, "term", term));
        return toResponse(row, paperTitle(request.sourcePaperId()));
    }

    @Transactional
    public GlossaryResponse update(Long projectId, Long id, Long userId, String roleCode,
                                   GlossaryRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        GlossaryTerm row = require(projectId, id);
        String term = requireText(request.term(), "术语不能为空");
        List<String> aliases = cleanAliases(request.aliases());
        validateStatus(request.status());
        validateSourcePaper(projectId, request.sourcePaperId());
        ensureNoConflict(projectId, id, term, aliases);

        row.setTerm(term);
        row.setAliases(toAliasesJson(aliases));
        row.setDefinition(trimToNull(request.definition()));
        row.setDomain(trimToNull(request.domain()));
        if (request.status() != null && !request.status().isBlank()) {
            row.setStatus(request.status().trim().toUpperCase(Locale.ROOT));
        }
        row.setSourcePaperId(request.sourcePaperId());
        row.setUpdatedBy(userId);
        mapper.updateById(row);
        auditService.record(userId, "GLOSSARY_UPDATE", "PROJECT_GLOSSARY", id,
                Map.of("projectId", projectId, "term", term));
        return toResponse(row, paperTitle(row.getSourcePaperId()));
    }

    @Transactional
    public void delete(Long projectId, Long id, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        GlossaryTerm row = require(projectId, id);
        int updated = mapper.update(null, new LambdaUpdateWrapper<GlossaryTerm>()
                .eq(GlossaryTerm::getId, id)
                .eq(GlossaryTerm::getProjectId, projectId)
                .eq(GlossaryTerm::getDeleted, 0L)
                .setSql("deleted = id"));
        if (updated == 0) {
            throw new BusinessException(ResultCode.NOT_FOUND, "术语不存在或已删除");
        }
        auditService.record(userId, "GLOSSARY_DELETE", "PROJECT_GLOSSARY", id,
                Map.of("projectId", projectId, "term", row.getTerm()));
    }

    /** 人工纠正重述结果：只覆盖传入字段，纠正后标记为已确认并记录前后值。 */
    @Transactional
    public GlossaryResponse correct(Long projectId, Long id, Long userId, String roleCode,
                                    GlossaryCorrectionRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        GlossaryTerm row = require(projectId, id);
        Map<String, Object> before = snapshot(row);
        boolean changed = false;
        if (request.term() != null && !request.term().isBlank()) {
            row.setTerm(requireText(request.term(), "术语不能为空"));
            changed = true;
        }
        if (request.aliases() != null) {
            row.setAliases(toAliasesJson(cleanAliases(request.aliases())));
            changed = true;
        }
        if (request.definition() != null && !request.definition().isBlank()) {
            row.setDefinition(request.definition().trim());
            changed = true;
        }
        if (!changed) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    "请至少填写术语、别名或释义中的一项");
        }
        ensureNoConflict(projectId, id, row.getTerm(), parseAliases(row.getAliases()));
        row.setStatus("CONFIRMED");
        row.setUpdatedBy(userId);
        mapper.updateById(row);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("projectId", projectId);
        detail.put("note", trimToNull(request.note()));
        detail.put("before", before);
        detail.put("after", snapshot(row));
        auditService.record(userId, "GLOSSARY_CORRECTION", "PROJECT_GLOSSARY", id, detail);
        return toResponse(row, paperTitle(row.getSourcePaperId()));
    }

    /**
     * 翻译一致性约束：只取「已确认」且命中该段原文的术语，作为译法约束注入提示词。
     * 没有命中返回空串，避免给每段都塞入整张术语表。
     */
    public String translationConstraints(Long projectId, String text) {
        if (projectId == null || text == null || text.isBlank()) {
            return "";
        }
        List<GlossaryTerm> confirmed = mapper.selectList(new LambdaQueryWrapper<GlossaryTerm>()
                .eq(GlossaryTerm::getProjectId, projectId)
                .eq(GlossaryTerm::getDeleted, 0L)
                .eq(GlossaryTerm::getStatus, "CONFIRMED"));
        List<GlossaryHitResponse> hits = matchTerms(confirmed, text);
        if (hits.isEmpty()) {
            return "";
        }
        StringBuilder block = new StringBuilder();
        for (GlossaryHitResponse hit : hits) {
            block.append("- ").append(hit.term());
            if (hit.aliases() != null && !hit.aliases().isEmpty()) {
                block.append("（别名：").append(String.join("、", hit.aliases())).append("）");
            }
            block.append("：").append(hit.definition() == null || hit.definition().isBlank()
                    ? "保持原文术语不译" : hit.definition().trim()).append('\n');
        }
        return block.toString().trim();
    }

    /**
     * 术语表版本：取最近一次变更时间（秒），无术语时为 0。
     * 增删改都会改变版本号，供摘要等产物判断缓存是否仍然有效。
     */
    public int versionOf(Long projectId) {
        GlossaryTerm latest = mapper.selectOne(new LambdaQueryWrapper<GlossaryTerm>()
                .eq(GlossaryTerm::getProjectId, projectId)
                .eq(GlossaryTerm::getDeleted, 0L)
                .orderByDesc(GlossaryTerm::getUpdatedAt)
                .last("LIMIT 1"));
        if (latest == null || latest.getUpdatedAt() == null) {
            return 0;
        }
        return (int) latest.getUpdatedAt().atZone(java.time.ZoneId.systemDefault()).toEpochSecond();
    }

    /** 运行期术语重述：命中术语表或疑似缩写时返回改写后的问句与上下文块。 */
    public Restatement restate(Long projectId, String text) {        if (projectId == null || text == null || text.isBlank()) {
            return EMPTY_RESTATEMENT;
        }
        List<GlossaryHitResponse> hits = matchTerms(activeTerms(projectId), text);
        List<String> abbreviations = detectAbbreviations(text, hits);
        if (hits.isEmpty() && abbreviations.isEmpty()) {
            return EMPTY_RESTATEMENT;
        }
        return new Restatement(text.trim(), buildRestatedText(text, hits), hits, abbreviations,
                buildContextBlock(hits, abbreviations));
    }

    private List<GlossaryTerm> activeTerms(Long projectId) {
        return mapper.selectList(new LambdaQueryWrapper<GlossaryTerm>()
                .eq(GlossaryTerm::getProjectId, projectId)
                .eq(GlossaryTerm::getDeleted, 0L)
                .ne(GlossaryTerm::getStatus, "DEPRECATED"));
    }

    private void ensureNoConflict(Long projectId, Long exceptId, String term, List<String> aliases) {
        List<GlossaryTerm> existing = mapper.selectList(new LambdaQueryWrapper<GlossaryTerm>()
                .eq(GlossaryTerm::getProjectId, projectId)
                .eq(GlossaryTerm::getDeleted, 0L));
        List<String> incoming = new ArrayList<>();
        incoming.add(normalize(term));
        aliases.forEach(alias -> incoming.add(normalize(alias)));
        String conflict = conflictTerm(existing, exceptId, incoming);
        if (conflict != null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "术语「" + conflict + "」在本项目已存在，请直接编辑该条目");
        }
    }

    private void validateStatus(String status) {
        if (status == null || status.isBlank()) {
            return;
        }
        String value = status.trim().toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(value)) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    "status 仅支持 CANDIDATE / CONFIRMED / DEPRECATED");
        }
    }

    private void validateSourcePaper(Long projectId, Long sourcePaperId) {
        if (sourcePaperId == null) {
            return;
        }
        Long count = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, sourcePaperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (count == null || count == 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "来源文献不属于当前项目");
        }
    }

    private GlossaryTerm require(Long projectId, Long id) {
        GlossaryTerm row = mapper.selectOne(new LambdaQueryWrapper<GlossaryTerm>()
                .eq(GlossaryTerm::getId, id)
                .eq(GlossaryTerm::getProjectId, projectId)
                .eq(GlossaryTerm::getDeleted, 0L)
                .last("LIMIT 1"));
        if (row == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "术语不存在或已删除");
        }
        return row;
    }

    private Map<String, Object> snapshot(GlossaryTerm row) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("term", row.getTerm());
        snapshot.put("aliases", parseAliases(row.getAliases()));
        snapshot.put("definition", row.getDefinition());
        snapshot.put("status", row.getStatus());
        return snapshot;
    }

    private String paperTitle(Long paperId) {
        return paperId == null ? null : paperTitles(List.of(paperId)).get(paperId);
    }

    private Map<Long, String> paperTitles(Collection<Long> paperIds) {
        if (paperIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> titles = new LinkedHashMap<>();
        for (Paper paper : paperMapper.selectBatchIds(paperIds)) {
            titles.put(paper.getId(), paper.getTitle());
        }
        return titles;
    }

    private GlossaryResponse toResponse(GlossaryTerm row, String sourcePaperTitle) {
        return new GlossaryResponse(row.getId(), row.getProjectId(), row.getTerm(),
                parseAliases(row.getAliases()), row.getDefinition(), row.getDomain(), row.getStatus(),
                row.getSourcePaperId(), sourcePaperTitle, row.getCreatedAt(), row.getUpdatedAt());
    }

    private String requireText(String value, String message) {
        String text = value == null ? "" : value.trim();
        if (text.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, message);
        }
        return text;
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private List<String> cleanAliases(List<String> aliases) {
        if (aliases == null) {
            return List.of();
        }
        return aliases.stream()
                .filter(alias -> alias != null && !alias.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private String toAliasesJson(List<String> aliases) {
        return aliases.isEmpty() ? null : JsonUtils.toJson(aliases);
    }

    /** 归一：去首尾空白、连续空白压成单个、转小写，用于判重与命中比对。 */
    public static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    public static List<String> parseAliases(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        List<?> parsed = JsonUtils.fromJson(json, List.class);
        if (parsed == null) {
            return List.of();
        }
        return parsed.stream().filter(item -> item != null && !String.valueOf(item).isBlank())
                .map(item -> String.valueOf(item).trim()).toList();
    }

    /** 返回与候选键冲突的既有术语名；无冲突返回 null。 */
    public static String conflictTerm(List<GlossaryTerm> existing, Long exceptId,
                                      List<String> candidateKeys) {
        Set<String> incoming = candidateKeys.stream().filter(key -> !key.isBlank())
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        for (GlossaryTerm row : existing) {
            if (exceptId != null && exceptId.equals(row.getId())) {
                continue;
            }
            for (String key : keysOf(row)) {
                if (incoming.contains(key)) {
                    return row.getTerm();
                }
            }
        }
        return null;
    }

    private static Set<String> keysOf(GlossaryTerm row) {
        Set<String> keys = new LinkedHashSet<>();
        String term = normalize(row.getTerm());
        if (!term.isEmpty()) {
            keys.add(term);
        }
        parseAliases(row.getAliases()).stream().map(GlossaryService::normalize)
                .filter(key -> !key.isEmpty()).forEach(keys::add);
        return keys;
    }

    /** 文本命中：术语或其别名出现在问句中即视为命中，长别名优先。 */
    public static List<GlossaryHitResponse> matchTerms(List<GlossaryTerm> terms, String text) {
        List<GlossaryHitResponse> hits = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return hits;
        }
        for (GlossaryTerm row : terms) {
            if (hits.size() >= MAX_HITS) {
                break;
            }
            List<String> keys = new ArrayList<>(keysOf(row));
            keys.sort((left, right) -> right.length() - left.length());
            String matched = null;
            for (String key : keys) {
                Matcher matcher = Pattern.compile(Pattern.quote(key),
                        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text);
                if (matcher.find()) {
                    matched = matcher.group();
                    break;
                }
            }
            if (matched == null) {
                continue;
            }
            hits.add(new GlossaryHitResponse(row.getId(), row.getTerm(), matched,
                    row.getDefinition(), row.getStatus(), parseAliases(row.getAliases())));
        }
        return hits;
    }

    /** 疑似缩写：大写短词，且不是已命中的术语或别名。 */
    public static List<String> detectAbbreviations(String text, List<GlossaryHitResponse> hits) {
        Set<String> known = new HashSet<>();
        hits.forEach(hit -> {
            known.add(normalize(hit.term()));
            known.add(normalize(hit.matchedText()));
            if (hit.aliases() != null) {
                hit.aliases().forEach(alias -> known.add(normalize(alias)));
            }
        });
        Set<String> found = new LinkedHashSet<>();
        Matcher matcher = ABBREVIATION.matcher(text == null ? "" : text);
        while (matcher.find() && found.size() < MAX_ABBREVIATIONS) {
            String token = matcher.group();
            if (!known.contains(normalize(token))) {
                found.add(token);
            }
        }
        return new ArrayList<>(found);
    }

    /** 重述问句：给命中的术语/缩写补一行释义，不改动其余文本。 */
    public static String buildRestatedText(String text, List<GlossaryHitResponse> hits) {
        if (text == null || hits.isEmpty()) {
            return text;
        }
        Map<String, String> replacements = new LinkedHashMap<>();
        for (GlossaryHitResponse hit : hits) {
            if (hit.definition() == null || hit.definition().isBlank()) {
                continue;
            }
            String key = normalize(hit.matchedText());
            if (key.isEmpty() || replacements.containsKey(key)) {
                continue;
            }
            replacements.put(key, hit.matchedText() + "（" + inlineDefinition(hit.definition()) + "）");
        }
        if (replacements.isEmpty()) {
            return text;
        }
        String alternatives = replacements.keySet().stream()
                .sorted((left, right) -> right.length() - left.length())
                .map(Pattern::quote)
                .collect(java.util.stream.Collectors.joining("|"));
        Matcher matcher = Pattern.compile(alternatives, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                .matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String replacement = replacements.get(normalize(matcher.group()));
            matcher.appendReplacement(result,
                    Matcher.quoteReplacement(replacement == null ? matcher.group() : replacement));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static String inlineDefinition(String definition) {
        String singleLine = definition.trim().replaceAll("\\s+", " ");
        return singleLine.length() > MAX_INLINE_DEFINITION
                ? singleLine.substring(0, MAX_INLINE_DEFINITION) + "…" : singleLine;
    }

    public static String buildContextBlock(List<GlossaryHitResponse> hits,
                                           List<String> abbreviations) {
        StringBuilder block = new StringBuilder();
        for (GlossaryHitResponse hit : hits) {
            block.append("- ").append(hit.term()).append("（命中：").append(hit.matchedText())
                    .append("）：")
                    .append(hit.definition() == null || hit.definition().isBlank()
                            ? "暂无释义，请按上下文给出无歧义表述" : hit.definition().trim())
                    .append('\n');
        }
        if (!abbreviations.isEmpty()) {
            block.append("- 疑似缩写（请按上下文展开后再作答）：")
                    .append(String.join("、", abbreviations)).append('\n');
        }
        return block.toString().trim();
    }

    /**
     * 重述结果：原问句、改写问句、命中的术语与疑似缩写。
     * isEmpty 为 true 时调用方应使用原始问句，不增加额外提示。
     */
    public record Restatement(String originalText, String restatedText,
                              List<GlossaryHitResponse> hits, List<String> abbreviations,
                              String contextBlock) {
        public boolean isEmpty() {
            return hits.isEmpty() && abbreviations.isEmpty();
        }
    }
}
