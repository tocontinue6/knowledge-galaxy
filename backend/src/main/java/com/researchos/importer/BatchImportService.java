package com.researchos.importer;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.importer.dto.BatchImportRequest;
import com.researchos.importer.dto.BatchImportResponse;
import com.researchos.importer.dto.BatchImportRowResult;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperImportMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.research.ResearchAchievement;
import com.researchos.research.mapper.ResearchAchievementMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 批量导入：论文元数据 / 参考文献 / 科研成果，支持 CSV 与 JSON 文本。
 * 逐行校验并回执，单行失败不阻断其它行；论文按 DOI 或标题在项目内查重。
 */
@Service
public class BatchImportService {

    private static final Set<String> TYPES = Set.of("PAPER", "REFERENCE", "ACHIEVEMENT");
    private static final Set<String> ACHIEVEMENT_TYPES = Set.of("PAPER", "PATENT", "COMPETITION", "SOFTWARE");
    private static final Set<String> ACHIEVEMENT_STATUSES =
            Set.of("IN_PROGRESS", "SUBMITTED", "PUBLISHED", "ACHIEVED");
    private static final Map<String, String> ACHIEVEMENT_TYPE_ALIASES = Map.of(
            "论文", "PAPER", "专利", "PATENT", "竞赛", "COMPETITION",
            "软件", "SOFTWARE", "软件著作权", "SOFTWARE");
    private static final Map<String, String> ACHIEVEMENT_STATUS_ALIASES = Map.of(
            "进行中", "IN_PROGRESS", "已提交", "SUBMITTED", "已发表", "PUBLISHED", "已取得", "ACHIEVED");
    private static final int MAX_ROWS = 500;
    private static final int MAX_CONTENT_CHARS = 2_000_000;
    private static final int MAX_AUTHOR_COUNT = 50;

    private final ProjectAccessGuard accessGuard;
    private final PaperMapper paperMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperImportMapper paperImportMapper;
    private final ResearchAchievementMapper achievementMapper;
    private final AuditService auditService;

    public BatchImportService(ProjectAccessGuard accessGuard, PaperMapper paperMapper,
                              ProjectPaperMapper projectPaperMapper, PaperImportMapper paperImportMapper,
                              ResearchAchievementMapper achievementMapper, AuditService auditService) {
        this.accessGuard = accessGuard;
        this.paperMapper = paperMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.paperImportMapper = paperImportMapper;
        this.achievementMapper = achievementMapper;
        this.auditService = auditService;
    }

    public BatchImportResponse importBatch(Long userId, String roleCode, BatchImportRequest request) {
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请提供导入内容");
        }
        String type = normalizeType(request.type());
        if (request.projectId() == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择导入目标项目");
        }
        Long projectId = request.projectId();
        accessGuard.require(projectId, userId, roleCode);
        String content = request.content() == null ? "" : request.content().trim();
        if (content.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "导入内容不能为空");
        }
        if (content.length() > MAX_CONTENT_CHARS) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "单次导入内容不能超过 2MB");
        }
        boolean json = "JSON".equals(normalizeFormat(request.format(), content));
        List<Map<String, String>> rows = json ? parseJsonRows(content) : parseCsvRows(content);
        if (rows.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "未解析到可导入的数据行，请检查表头或 JSON 结构");
        }
        if (rows.size() > MAX_ROWS) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "单次最多导入 " + MAX_ROWS + " 行");
        }

        List<BatchImportRowResult> results = new ArrayList<>();
        int success = 0;
        int duplicate = 0;
        int invalid = 0;
        int index = 0;
        for (Map<String, String> row : rows) {
            index++;
            if (row.values().stream().allMatch(value -> value == null || value.isBlank())) {
                continue;
            }
            int rowNumber = json ? index : index + 1;
            try {
                Long targetId = "ACHIEVEMENT".equals(type)
                        ? importAchievement(projectId, userId, row)
                        : importPaper(projectId, userId, type, row);
                success++;
                results.add(new BatchImportRowResult(rowNumber, "SUCCESS", "导入成功", targetId));
            } catch (DuplicateRowException ex) {
                duplicate++;
                results.add(new BatchImportRowResult(rowNumber, "DUPLICATE", ex.getMessage(), ex.targetId()));
            } catch (BusinessException ex) {
                invalid++;
                results.add(new BatchImportRowResult(rowNumber, "INVALID", ex.getMessage(), null));
            } catch (RuntimeException ex) {
                invalid++;
                results.add(new BatchImportRowResult(rowNumber, "INVALID",
                        "导入失败：" + ex.getMessage(), null));
            }
        }
        auditService.record(userId, "BATCH_IMPORT", "PROJECT", projectId,
                Map.of("type", type, "success", success, "duplicate", duplicate, "invalid", invalid));
        return new BatchImportResponse(type, results.size(), success, duplicate, invalid, results);
    }

    // ---------------------------------------------------------------- 论文/参考文献

    private Long importPaper(Long projectId, Long userId, String type, Map<String, String> row) {
        String title = trimToNull(field(row, "title", "标题", "题目", "题名"));
        if (title == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "标题不能为空");
        }
        title = truncate(title, 500);
        String doi = normalizeDoi(field(row, "doi"));
        Long duplicateId = paperImportMapper.selectDuplicatePaperId(projectId, doi, title);
        if (duplicateId != null) {
            throw new DuplicateRowException("与项目内已有文献重复（ID " + duplicateId + "）", duplicateId);
        }
        List<String> authors = splitAuthors(field(row, "authors", "作者"));
        Paper paper = new Paper();
        paper.setTitle(title);
        paper.setAuthors(authors.isEmpty() ? null : JsonUtils.toJson(authors));
        paper.setDoi(doi);
        paper.setJournal(truncate(trimToNull(field(row, "journal", "期刊", "来源", "会议")), 255));
        paper.setAbstractText(truncate(trimToNull(field(row, "abstract", "摘要")), 5000));
        paper.setPublicationYear(parseYear(field(row, "year", "年份", "发表年份", "出版年份")));
        paper.setParseStatus("PENDING");
        paper.setPageCount(0);
        paper.setChunkCount(0);
        paper.setMetadataSource("REFERENCE".equals(type) ? "BATCH_REFERENCE" : "BATCH_PAPER");
        paper.setCreatedBy(userId);
        paper.setUpdatedBy(userId);
        paperMapper.insert(paper);

        ProjectPaper link = new ProjectPaper();
        link.setProjectId(projectId);
        link.setPaperId(paper.getId());
        link.setAddedBy(userId);
        link.setReadingStatus("UNREAD");
        link.setIsFavorite(0);
        link.setCreatedBy(userId);
        link.setUpdatedBy(userId);
        projectPaperMapper.insert(link);
        return paper.getId();
    }

    // ---------------------------------------------------------------- 科研成果

    private Long importAchievement(Long projectId, Long userId, Map<String, String> row) {
        String title = trimToNull(field(row, "title", "成果名称", "标题"));
        if (title == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "成果名称不能为空");
        }
        title = truncate(title, 255);
        Long duplicate = achievementMapper.selectCount(new LambdaQueryWrapper<ResearchAchievement>()
                .eq(ResearchAchievement::getProjectId, projectId)
                .eq(ResearchAchievement::getTitle, title)
                .eq(ResearchAchievement::getDeleted, 0L));
        if (duplicate != null && duplicate > 0) {
            throw new DuplicateRowException("项目内已存在同名成果");
        }
        ResearchAchievement achievement = new ResearchAchievement();
        achievement.setProjectId(projectId);
        achievement.setTitle(title);
        achievement.setAchievementType(normalizeAlias(field(row, "achievementType", "成果类型", "类型"),
                ACHIEVEMENT_TYPES, ACHIEVEMENT_TYPE_ALIASES, "PAPER", "成果类型"));
        achievement.setStatus(normalizeAlias(field(row, "status", "状态", "成果状态"),
                ACHIEVEMENT_STATUSES, ACHIEVEMENT_STATUS_ALIASES, "IN_PROGRESS", "成果状态"));
        achievement.setAchievedAt(parseDate(field(row, "achievedAt", "取得时间", "时间", "日期")));
        achievement.setVenue(truncate(trimToNull(field(row, "venue", "期刊或会议", "期刊", "会议")), 255));
        achievement.setAuthorOrder(truncate(trimToNull(field(row, "authorOrder", "作者排序", "排名")), 64));
        achievement.setDescription(truncate(trimToNull(field(row, "description", "说明", "简介")), 2000));
        achievement.setPublicVisible(parseFlag(field(row, "publicVisible", "是否公开", "公开")));
        achievement.setCreatedBy(userId);
        achievement.setUpdatedBy(userId);
        achievementMapper.insert(achievement);
        return achievement.getId();
    }

    // ---------------------------------------------------------------- 解析

    private List<Map<String, String>> parseJsonRows(String content) {
        List<?> list = JsonUtils.fromJson(content, List.class);
        if (list == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "JSON 格式不正确，应为对象数组，例如 [{\"title\":\"...\"}]");
        }
        List<Map<String, String>> rows = new ArrayList<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> map) {
                Map<String, String> row = new LinkedHashMap<>();
                map.forEach((key, value) -> row.put(String.valueOf(key).trim()
                        .toLowerCase(Locale.ROOT), value == null ? null : String.valueOf(value).trim()));
                rows.add(row);
            }
        }
        return rows;
    }

    private List<Map<String, String>> parseCsvRows(String content) {
        String text = content.startsWith("\uFEFF") ? content.substring(1) : content;
        List<List<String>> rawRows = splitCsv(text);
        List<Map<String, String>> rows = new ArrayList<>();
        List<String> header = null;
        for (List<String> cells : rawRows) {
            if (cells.stream().allMatch(String::isBlank)) {
                continue;
            }
            if (header == null) {
                header = cells;
                continue;
            }
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 0; i < header.size(); i++) {
                String key = header.get(i).trim().toLowerCase(Locale.ROOT);
                if (key.isEmpty()) {
                    continue;
                }
                row.put(key, i < cells.size() ? cells.get(i).trim() : null);
            }
            rows.add(row);
        }
        if (header == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "CSV 需要包含表头行");
        }
        return rows;
    }

    /** 最小 CSV 解析：支持引号包裹、双引号转义与字段内逗号 */
    private List<List<String>> splitCsv(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    cell.append(ch);
                }
                continue;
            }
            if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                cells.add(cell.toString());
                cell.setLength(0);
            } else if (ch == '\n') {
                cells.add(cell.toString());
                cell.setLength(0);
                rows.add(cells);
                cells = new ArrayList<>();
            } else if (ch != '\r') {
                cell.append(ch);
            }
        }
        if (cell.length() > 0 || !cells.isEmpty()) {
            cells.add(cell.toString());
            rows.add(cells);
        }
        return rows;
    }

    // ---------------------------------------------------------------- 工具

    private String normalizeType(String type) {
        String upper = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
        if (!TYPES.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "不支持的导入类型：" + type + "（可选 PAPER / REFERENCE / ACHIEVEMENT）");
        }
        return upper;
    }

    private String normalizeFormat(String format, String content) {
        String upper = format == null ? "" : format.trim().toUpperCase(Locale.ROOT);
        if ("CSV".equals(upper) || "JSON".equals(upper)) {
            return upper;
        }
        return content.startsWith("[") ? "JSON" : "CSV";
    }

    private String field(Map<String, String> row, String... names) {
        for (String name : names) {
            String value = row.get(name.toLowerCase(Locale.ROOT));
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String normalizeDoi(String raw) {
        String doi = trimToNull(raw);
        if (doi == null) {
            return null;
        }
        String lower = doi.toLowerCase(Locale.ROOT);
        for (String prefix : List.of("https://doi.org/", "http://doi.org/", "https://dx.doi.org/",
                "http://dx.doi.org/", "doi:")) {
            if (lower.startsWith(prefix)) {
                doi = doi.substring(prefix.length()).trim();
                break;
            }
        }
        return truncate(trimToNull(doi), 128);
    }

    private List<String> splitAuthors(String raw) {
        String text = trimToNull(raw);
        if (text == null) {
            return List.of();
        }
        List<String> authors = new ArrayList<>();
        for (String part : text.split("[;；|]")) {
            String name = trimToNull(part);
            if (name != null) {
                authors.add(name);
            }
            if (authors.size() >= MAX_AUTHOR_COUNT) {
                break;
            }
        }
        return authors.stream().distinct().toList();
    }

    private Integer parseYear(String raw) {
        String text = trimToNull(raw);
        if (text == null) {
            return null;
        }
        // 兼容 "2023" 与 "2023-05-01" 两种写法
        String digits = text.length() > 4 ? text.substring(0, 4) : text;
        try {
            int year = Integer.parseInt(digits.trim());
            if (year < 1900 || year > 2100) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "年份必须在 1900-2100 之间");
            }
            return year;
        } catch (NumberFormatException ex) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "年份格式不正确：" + text);
        }
    }

    private LocalDate parseDate(String raw) {
        String text = trimToNull(raw);
        if (text == null) {
            return null;
        }
        String normalized = text.replace('/', '-').replace('.', '-')
                .replace("年", "-").replace("月", "-").replace("日", "");
        try {
            return LocalDate.parse(normalized);
        } catch (RuntimeException ex) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "日期格式不正确，应为 yyyy-MM-dd：" + text);
        }
    }

    private String normalizeAlias(String raw, Set<String> allowed, Map<String, String> aliases,
                                  String fallback, String label) {
        String value = trimToNull(raw);
        if (value == null) {
            return fallback;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (allowed.contains(upper)) {
            return upper;
        }
        String alias = aliases.get(value);
        if (alias != null) {
            return alias;
        }
        throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的" + label + "：" + value);
    }

    private Integer parseFlag(String raw) {
        String value = trimToNull(raw);
        if (value == null) {
            return 0;
        }
        String normalized = value.toUpperCase(Locale.ROOT);
        return "1".equals(normalized) || "TRUE".equals(normalized) || "是".equals(value)
                || "公开".equals(value) ? 1 : 0;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    /** 行级重复：按重复处理并在回执中带出已存在记录 ID */
    private static final class DuplicateRowException extends RuntimeException {

        private final Long targetId;

        private DuplicateRowException(String message) {
            this(message, null);
        }

        private DuplicateRowException(String message, Long targetId) {
            super(message);
            this.targetId = targetId;
        }

        private Long targetId() {
            return targetId;
        }
    }
}
