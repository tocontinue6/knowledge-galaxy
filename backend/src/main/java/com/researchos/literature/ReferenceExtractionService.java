package com.researchos.literature;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.literature.mapper.PaperPageMapper;
import com.researchos.literature.mapper.PaperReferenceMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 参考文献自动抽取：从文献页文本里按行识别参考文献条目，写入 biz_paper_reference。
 * 定位策略：命中「References / 参考文献」标记的页 + 最后 8 页，两者取并集；
 * 识别策略：行长 >= 30 且包含 DOI（10.xxxx/...）或 19xx/20xx 年份；
 * 去重策略：按 DOI 优先、其次按标题，并与库内已有引用关系比对。
 */
@Service
public class ReferenceExtractionService {

    private static final Logger log = LoggerFactory.getLogger(ReferenceExtractionService.class);
    private static final List<String> SECTION_MARKERS = List.of("references", "参考文献");
    private static final int LAST_PAGES = 8;
    private static final int MIN_LINE_LENGTH = 30;
    private static final int MAX_REFERENCES = 200;
    private static final int MAX_TITLE_LENGTH = 1000;
    private static final int MAX_RAW_LENGTH = 2000;
    /** DOI 形如 10.1000/xyz123，后缀遇到空白或分隔符即结束 */
    private static final Pattern DOI_PATTERN =
            Pattern.compile("10\\.\\d{4,9}/[^\\s,;]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern YEAR_PATTERN = Pattern.compile("(?:19|20)\\d{2}");
    /** 行首编号：[12] / (12) / 12. / 12) */
    private static final Pattern LEADING_INDEX_PATTERN =
            Pattern.compile("^\\s*(?:\\[\\d{1,4}\\]|\\(\\d{1,4}\\)|\\d{1,4}[.)])\\s*");

    private final PaperService paperService;
    private final PaperPageMapper paperPageMapper;
    private final PaperReferenceMapper referenceMapper;
    private final AuditService auditService;

    public ReferenceExtractionService(PaperService paperService, PaperPageMapper paperPageMapper,
                                      PaperReferenceMapper referenceMapper, AuditService auditService) {
        this.paperService = paperService;
        this.paperPageMapper = paperPageMapper;
        this.referenceMapper = referenceMapper;
        this.auditService = auditService;
    }

    /**
     * 执行抽取，返回本次新增的引用条数（已存在的条目按去重规则跳过）。
     */
    @Transactional(rollbackFor = Exception.class)
    public int extract(Long paperId, Long userId, String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);

        List<PaperPage> pages = paperPageMapper.selectList(new LambdaQueryWrapper<PaperPage>()
                .eq(PaperPage::getPaperId, paperId)
                .eq(PaperPage::getDeleted, 0L)
                .orderByAsc(PaperPage::getPageNumber));
        if (pages.isEmpty()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "文献尚未解析出正文，无法抽取参考文献");
        }

        int lastPage = pages.get(pages.size() - 1).getPageNumber();
        Set<String> seenKeys = existingKeys(paperId);
        int created = 0;
        for (PaperPage page : pages) {
            if (created >= MAX_REFERENCES) {
                break;
            }
            if (!isCandidatePage(page, lastPage)) {
                continue;
            }
            created += extractFromPage(page, paperId, seenKeys, MAX_REFERENCES - created);
        }

        log.info("参考文献自动抽取完成 paperId={} created={}", paperId, created);
        auditService.record(userId, "REFERENCE_EXTRACT", "PAPER", paperId,
                Map.of("created", created));
        return created;
    }

    /** 参考文献页 = 含 References / 参考文献 标记的页，或文档最后 8 页 */
    private boolean isCandidatePage(PaperPage page, int lastPage) {
        Integer pageNumber = page.getPageNumber();
        if (pageNumber == null) {
            return false;
        }
        if (pageNumber > lastPage - LAST_PAGES) {
            return true;
        }
        String text = page.getPageText();
        if (text == null || text.isBlank()) {
            return false;
        }
        String lower = text.toLowerCase();
        for (String marker : SECTION_MARKERS) {
            if (lower.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private int extractFromPage(PaperPage page, Long paperId, Set<String> seenKeys, int remaining) {
        String text = page.getPageText();
        if (text == null || text.isBlank()) {
            return 0;
        }
        int created = 0;
        for (String rawLine : text.split("\\r?\\n")) {
            if (created >= remaining) {
                break;
            }
            String line = rawLine.trim();
            if (line.length() < MIN_LINE_LENGTH) {
                continue;
            }
            String doi = findDoi(line);
            Integer year = findYear(line);
            if (doi == null && year == null) {
                continue;
            }
            String title = buildTitle(line);
            String key = buildKey(doi, title);
            if (key == null || !seenKeys.add(key)) {
                continue;
            }

            PaperReference entity = new PaperReference();
            entity.setPaperId(paperId);
            entity.setCitedTitle(title);
            entity.setCitedDoi(doi);
            entity.setCitedYear(year);
            entity.setRawText(truncate(line, MAX_RAW_LENGTH));
            referenceMapper.insert(entity);
            created++;
        }
        return created;
    }

    /** 库内已有引用的去重键：DOI 优先，其次标题 */
    private Set<String> existingKeys(Long paperId) {
        Set<String> keys = new HashSet<>();
        List<PaperReference> existing = referenceMapper.selectList(new LambdaQueryWrapper<PaperReference>()
                .eq(PaperReference::getPaperId, paperId)
                .eq(PaperReference::getDeleted, 0L));
        for (PaperReference reference : existing) {
            String key = buildKey(reference.getCitedDoi(), reference.getCitedTitle());
            if (key != null) {
                keys.add(key);
            }
        }
        return keys;
    }

    private String buildKey(String doi, String title) {
        if (doi != null && !doi.isBlank()) {
            return "doi:" + doi.trim().toLowerCase();
        }
        if (title != null && !title.isBlank()) {
            return "title:" + title.trim().toLowerCase().replaceAll("\\s+", " ");
        }
        return null;
    }

    private String findDoi(String line) {
        Matcher matcher = DOI_PATTERN.matcher(line);
        if (!matcher.find()) {
            return null;
        }
        // 去掉 DOI 结尾的句号、逗号、右括号等标点
        return matcher.group().replaceAll("[.,;:)\\]}]+$", "");
    }

    private Integer findYear(String line) {
        Matcher matcher = YEAR_PATTERN.matcher(line);
        if (!matcher.find()) {
            return null;
        }
        return Integer.parseInt(matcher.group());
    }

    /**
     * 标题推断：去掉行首编号，截断到年份之前；截断结果过短时回退整行。
     * 参考文献行的完整信息仍保留在 rawText，标题只用于列表快速识别。
     */
    private String buildTitle(String line) {
        String cleaned = LEADING_INDEX_PATTERN.matcher(line).replaceFirst("");
        Matcher yearMatcher = YEAR_PATTERN.matcher(cleaned);
        if (yearMatcher.find() && yearMatcher.start() >= 20) {
            cleaned = cleaned.substring(0, yearMatcher.start());
        }
        cleaned = cleaned.replaceAll("[\\s.,;:]+$", "").trim();
        return truncate(cleaned.isEmpty() ? line : cleaned, MAX_TITLE_LENGTH);
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
