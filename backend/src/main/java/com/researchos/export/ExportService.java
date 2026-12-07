package com.researchos.export;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.util.JsonUtils;
import com.researchos.export.dto.ExportFile;
import com.researchos.export.dto.ExportRow;
import com.researchos.export.dto.ExportSection;
import com.researchos.export.dto.ProjectExportBundle;
import com.researchos.graph.KnowledgeRelation;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.insight.ResearchGap;
import com.researchos.insight.mapper.ResearchGapMapper;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.project.Project;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.research.ResearchAchievement;
import com.researchos.research.ResearchDataset;
import com.researchos.research.ResearchExperiment;
import com.researchos.research.ResearchIdea;
import com.researchos.research.ResearchModel;
import com.researchos.research.mapper.ResearchAchievementMapper;
import com.researchos.research.mapper.ResearchDatasetMapper;
import com.researchos.research.mapper.ResearchExperimentMapper;
import com.researchos.research.mapper.ResearchIdeaMapper;
import com.researchos.research.mapper.ResearchModelMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 项目数据导出用例：把项目内的知识、关系、空白、想法、数据集、模型、实验、成果
 * 统一压平成"分区 + 行"结构，再渲染成 JSON / CSV / Markdown。
 * 权限一律先经 ProjectAccessGuard，再按 project_id 过滤，各资源复用既有实体 Mapper。
 */
@Service
public class ExportService {

    /** 单类数据最多导出行数，避免一次导出把内存与响应体撑爆 */
    private static final int MAX_ROWS = 5000;
    private static final DateTimeFormatter DATE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** CSV 公式注入风险前缀：以这些字符开头的单元格会被表格软件当作公式执行 */
    private static final String FORMULA_PREFIX_CHARS = "=+-@\t\r";

    private final ProjectAccessGuard accessGuard;
    private final KnowledgeItemMapper knowledgeItemMapper;
    private final KnowledgeRelationMapper knowledgeRelationMapper;
    private final ResearchGapMapper researchGapMapper;
    private final ResearchIdeaMapper researchIdeaMapper;
    private final ResearchDatasetMapper researchDatasetMapper;
    private final ResearchModelMapper researchModelMapper;
    private final ResearchExperimentMapper researchExperimentMapper;
    private final ResearchAchievementMapper researchAchievementMapper;

    public ExportService(ProjectAccessGuard accessGuard, KnowledgeItemMapper knowledgeItemMapper,
                         KnowledgeRelationMapper knowledgeRelationMapper, ResearchGapMapper researchGapMapper,
                         ResearchIdeaMapper researchIdeaMapper, ResearchDatasetMapper researchDatasetMapper,
                         ResearchModelMapper researchModelMapper, ResearchExperimentMapper researchExperimentMapper,
                         ResearchAchievementMapper researchAchievementMapper) {
        this.accessGuard = accessGuard;
        this.knowledgeItemMapper = knowledgeItemMapper;
        this.knowledgeRelationMapper = knowledgeRelationMapper;
        this.researchGapMapper = researchGapMapper;
        this.researchIdeaMapper = researchIdeaMapper;
        this.researchDatasetMapper = researchDatasetMapper;
        this.researchModelMapper = researchModelMapper;
        this.researchExperimentMapper = researchExperimentMapper;
        this.researchAchievementMapper = researchAchievementMapper;
    }

    public ExportFile export(Long projectId, Long userId, String roleCode, String format) {
        Project project = accessGuard.require(projectId, userId, roleCode);
        ExportFormat exportFormat = ExportFormat.parse(format);
        ProjectExportBundle bundle = buildBundle(project);
        byte[] content = switch (exportFormat) {
            case JSON -> JsonUtils.toJson(bundle).getBytes(StandardCharsets.UTF_8);
            // CSV 前置 BOM，保证 Excel 直接打开时中文不乱码
            case CSV -> ("\uFEFF" + renderCsv(bundle)).getBytes(StandardCharsets.UTF_8);
            case MARKDOWN -> renderMarkdown(bundle).getBytes(StandardCharsets.UTF_8);
        };
        String fileName = "project-" + project.getId() + "-export." + exportFormat.getExtension();
        return new ExportFile(fileName, exportFormat.getContentType(), content);
    }

    private ProjectExportBundle buildBundle(Project project) {
        Long projectId = project.getId();
        List<ExportSection> sections = new ArrayList<>();
        sections.add(new ExportSection("knowledge", "知识条目", knowledgeRows(projectId)));
        sections.add(new ExportSection("relations", "知识关系", relationRows(projectId)));
        sections.add(new ExportSection("gaps", "科研空白", gapRows(projectId)));
        sections.add(new ExportSection("ideas", "科研想法", ideaRows(projectId)));
        sections.add(new ExportSection("datasets", "数据集", datasetRows(projectId)));
        sections.add(new ExportSection("models", "模型与算法", modelRows(projectId)));
        sections.add(new ExportSection("experiments", "实验记录", experimentRows(projectId)));
        sections.add(new ExportSection("achievements", "科研成果", achievementRows(projectId)));
        return new ProjectExportBundle(
                new ProjectExportBundle.ProjectSummary(project.getId(), project.getName(),
                        project.getDescription(), project.getResearchField(), project.getStatus(),
                        text(project.getStartDate()), text(project.getEndDate())),
                DATE_TIME_FORMAT.format(LocalDateTime.now()), sections);
    }

    private List<ExportRow> knowledgeRows(Long projectId) {
        return knowledgeItemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                        .eq(KnowledgeItem::getProjectId, projectId)
                        .eq(KnowledgeItem::getDeleted, 0L)
                        .orderByAsc(KnowledgeItem::getId)
                        .last("LIMIT " + MAX_ROWS))
                .stream()
                .map(item -> new ExportRow(item.getId(), item.getTitle(),
                        joinNonBlank(item.getKnowledgeType(), item.getResearchField()),
                        item.getReviewStatus(), item.getContent()))
                .toList();
    }

    private List<ExportRow> relationRows(Long projectId) {
        return knowledgeRelationMapper.selectList(new LambdaQueryWrapper<KnowledgeRelation>()
                        .eq(KnowledgeRelation::getProjectId, projectId)
                        .eq(KnowledgeRelation::getDeleted, 0L)
                        .orderByAsc(KnowledgeRelation::getId)
                        .last("LIMIT " + MAX_ROWS))
                .stream()
                .map(relation -> new ExportRow(relation.getId(),
                        relation.getLabel() == null || relation.getLabel().isBlank()
                                ? relation.getRelationType() : relation.getLabel(),
                        joinNonBlank(relation.getRelationType(),
                                relation.getSourceKnowledgeId() + " -> " + relation.getTargetKnowledgeId()),
                        relation.getReviewStatus(), relation.getDescription()))
                .toList();
    }

    private List<ExportRow> gapRows(Long projectId) {
        return researchGapMapper.selectList(new LambdaQueryWrapper<ResearchGap>()
                        .eq(ResearchGap::getProjectId, projectId)
                        .eq(ResearchGap::getDeleted, 0L)
                        .orderByAsc(ResearchGap::getId)
                        .last("LIMIT " + MAX_ROWS))
                .stream()
                .map(gap -> new ExportRow(gap.getId(), gap.getTitle(), gap.getGapType(),
                        gap.getStatus(), gap.getDescription()))
                .toList();
    }

    private List<ExportRow> ideaRows(Long projectId) {
        return researchIdeaMapper.selectList(new LambdaQueryWrapper<ResearchIdea>()
                        .eq(ResearchIdea::getProjectId, projectId)
                        .eq(ResearchIdea::getDeleted, 0L)
                        .orderByAsc(ResearchIdea::getId)
                        .last("LIMIT " + MAX_ROWS))
                .stream()
                .map(idea -> new ExportRow(idea.getId(), idea.getTitle(), idea.getPriority(),
                        idea.getStatus(), idea.getContent()))
                .toList();
    }

    private List<ExportRow> datasetRows(Long projectId) {
        return researchDatasetMapper.selectList(new LambdaQueryWrapper<ResearchDataset>()
                        .eq(ResearchDataset::getProjectId, projectId)
                        .eq(ResearchDataset::getDeleted, 0L)
                        .orderByAsc(ResearchDataset::getId)
                        .last("LIMIT " + MAX_ROWS))
                .stream()
                .map(dataset -> new ExportRow(dataset.getId(), dataset.getName(),
                        joinNonBlank(dataset.getDataType(), dataset.getDomain()), dataset.getVisibility(),
                        dataset.getDescription()))
                .toList();
    }

    private List<ExportRow> modelRows(Long projectId) {
        return researchModelMapper.selectList(new LambdaQueryWrapper<ResearchModel>()
                        .eq(ResearchModel::getProjectId, projectId)
                        .eq(ResearchModel::getDeleted, 0L)
                        .orderByAsc(ResearchModel::getId)
                        .last("LIMIT " + MAX_ROWS))
                .stream()
                .map(model -> new ExportRow(model.getId(), model.getName(), model.getCategory(),
                        model.getVisibility(), model.getPrinciple()))
                .toList();
    }

    private List<ExportRow> experimentRows(Long projectId) {
        return researchExperimentMapper.selectList(new LambdaQueryWrapper<ResearchExperiment>()
                        .eq(ResearchExperiment::getProjectId, projectId)
                        .eq(ResearchExperiment::getDeleted, 0L)
                        .orderByAsc(ResearchExperiment::getId)
                        .last("LIMIT " + MAX_ROWS))
                .stream()
                .map(experiment -> new ExportRow(experiment.getId(), experiment.getName(),
                        joinNonBlank(experiment.getModelName(), experiment.getDatasetName()),
                        experiment.getStatus(), experiment.getResultSummary()))
                .toList();
    }

    private List<ExportRow> achievementRows(Long projectId) {
        return researchAchievementMapper.selectList(new LambdaQueryWrapper<ResearchAchievement>()
                        .eq(ResearchAchievement::getProjectId, projectId)
                        .eq(ResearchAchievement::getDeleted, 0L)
                        .orderByAsc(ResearchAchievement::getId)
                        .last("LIMIT " + MAX_ROWS))
                .stream()
                .map(achievement -> new ExportRow(achievement.getId(), achievement.getTitle(),
                        joinNonBlank(achievement.getAchievementType(),
                                achievement.getAchievedAt() == null ? null
                                        : achievement.getAchievedAt().toString(),
                                achievement.getVenue()),
                        achievement.getStatus(), achievement.getDescription()))
                .toList();
    }

    private String renderCsv(ProjectExportBundle bundle) {
        StringBuilder builder = new StringBuilder();
        builder.append("section,sectionLabel,id,title,detail,status,content\n");
        for (ExportSection section : bundle.sections()) {
            for (ExportRow row : section.rows()) {
                builder.append(csvCell(section.key())).append(',')
                        .append(csvCell(section.label())).append(',')
                        .append(csvCell(row.id() == null ? null : String.valueOf(row.id()))).append(',')
                        .append(csvCell(row.title())).append(',')
                        .append(csvCell(row.detail())).append(',')
                        .append(csvCell(row.status())).append(',')
                        .append(csvCell(row.content())).append('\n');
            }
        }
        return builder.toString();
    }

    private String renderMarkdown(ProjectExportBundle bundle) {
        StringBuilder builder = new StringBuilder();
        ProjectExportBundle.ProjectSummary project = bundle.project();
        builder.append("# 项目导出：").append(mdInline(project.name())).append('\n').append('\n');
        builder.append("- 项目 ID：").append(project.id()).append('\n');
        builder.append("- 研究领域：").append(mdInline(project.researchField())).append('\n');
        builder.append("- 项目状态：").append(mdInline(project.status())).append('\n');
        builder.append("- 起止日期：").append(mdInline(project.startDate())).append(" ~ ")
                .append(mdInline(project.endDate())).append('\n');
        builder.append("- 导出时间：").append(bundle.exportedAt()).append('\n');
        if (project.description() != null && !project.description().isBlank()) {
            builder.append('\n').append("> ").append(mdInline(project.description())).append('\n');
        }
        for (ExportSection section : bundle.sections()) {
            builder.append('\n').append("## ").append(section.label())
                    .append("（").append(section.rows().size()).append("）").append('\n').append('\n');
            if (section.rows().isEmpty()) {
                builder.append("暂无数据\n");
                continue;
            }
            for (ExportRow row : section.rows()) {
                builder.append("- **#").append(row.id()).append(' ').append(mdInline(row.title())).append("**");
                String meta = joinNonBlank(row.detail(), row.status());
                if (meta != null) {
                    builder.append(" — ").append(mdInline(meta));
                }
                builder.append('\n');
                if (row.content() != null && !row.content().isBlank()) {
                    for (String line : row.content().split("\\R")) {
                        if (!line.isBlank()) {
                            builder.append("  > ").append(line.trim()).append('\n');
                        }
                    }
                }
            }
        }
        return builder.toString();
    }

    /**
     * CSV 单元格转义：先防公式注入（前置单引号），再按 RFC 4180 处理引号与分隔符。
     */
    private String csvCell(String value) {
        if (value == null) {
            return "";
        }
        String text = value;
        if (!text.isEmpty() && FORMULA_PREFIX_CHARS.indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        boolean needQuote = text.indexOf(',') >= 0 || text.indexOf('"') >= 0
                || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
        if (needQuote) {
            text = "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    /** Markdown 行内文本：压缩空白，避免换行破坏列表结构 */
    private String mdInline(String value) {
        if (value == null || value.isBlank()) {
            return "—";
        }
        return value.replaceAll("\\s+", " ").trim();
    }

    private String text(LocalDate value) {
        return value == null ? null : value.toString();
    }

    private String joinNonBlank(String... values) {
        StringBuilder builder = new StringBuilder();
        for (String value : values) {
            if (value == null || value.isBlank()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(" · ");
            }
            builder.append(value);
        }
        return builder.length() == 0 ? null : builder.toString();
    }
}
