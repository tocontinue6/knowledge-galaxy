package com.researchos.research;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.research.dto.AchievementRequest;
import com.researchos.research.dto.AchievementResponse;
import com.researchos.research.dto.DatasetRequest;
import com.researchos.research.dto.DatasetResponse;
import com.researchos.research.dto.ExperimentRequest;
import com.researchos.research.dto.ExperimentResponse;
import com.researchos.research.dto.IdeaRequest;
import com.researchos.research.dto.IdeaResponse;
import com.researchos.research.dto.ModelRequest;
import com.researchos.research.dto.ModelResponse;
import com.researchos.research.mapper.ResearchAchievementMapper;
import com.researchos.research.mapper.ResearchDatasetMapper;
import com.researchos.research.mapper.ResearchExperimentMapper;
import com.researchos.research.mapper.ResearchIdeaMapper;
import com.researchos.research.mapper.ResearchModelMapper;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 科研过程资产用例：科研想法、数据集、模型算法、实验记录、科研成果的统一 CRUD。
 * 五类资源共用同一套项目归属校验、分页与软删除规则，差异集中在字段映射与枚举校验。
 * 更新沿用项目内既有约定：MyBatis-Plus 忽略 null 字段，前端未填写的可选字段保持库中原值；
 * 删除写 deleted = 本行 id。
 */
@Service
public class ResearchAssetService {

    private static final int MAX_PAGE_SIZE = 100;

    private static final Set<String> IDEA_STATUSES = Set.of("DRAFT", "IN_PROGRESS", "VALIDATED", "ARCHIVED");
    private static final Set<String> EXPERIMENT_STATUSES = Set.of("PLANNED", "RUNNING", "COMPLETED", "FAILED");
    private static final Set<String> ACHIEVEMENT_TYPES = Set.of("PAPER", "PATENT", "COMPETITION", "SOFTWARE");
    private static final Set<String> ACHIEVEMENT_STATUSES =
            Set.of("IN_PROGRESS", "SUBMITTED", "PUBLISHED", "ACHIEVED");
    private static final Set<String> VISIBILITIES = Set.of("PRIVATE", "PUBLIC");

    private final ResearchIdeaMapper ideaMapper;
    private final ResearchDatasetMapper datasetMapper;
    private final ResearchModelMapper modelMapper;
    private final ResearchExperimentMapper experimentMapper;
    private final ResearchAchievementMapper achievementMapper;
    private final ProjectAccessGuard accessGuard;
    private final AuditService auditService;

    public ResearchAssetService(ResearchIdeaMapper ideaMapper, ResearchDatasetMapper datasetMapper,
                                ResearchModelMapper modelMapper, ResearchExperimentMapper experimentMapper,
                                ResearchAchievementMapper achievementMapper,
                                ProjectAccessGuard accessGuard, AuditService auditService) {
        this.ideaMapper = ideaMapper;
        this.datasetMapper = datasetMapper;
        this.modelMapper = modelMapper;
        this.experimentMapper = experimentMapper;
        this.achievementMapper = achievementMapper;
        this.accessGuard = accessGuard;
        this.auditService = auditService;
    }

    // -----------------------------------------------------------------------
    // 科研想法
    // -----------------------------------------------------------------------

    public PageResult<IdeaResponse> listIdeas(Long projectId, Long userId, String roleCode,
                                              String keyword, int pageNum, int pageSize) {
        accessGuard.require(projectId, userId, roleCode);
        LambdaQueryWrapper<ResearchIdea> wrapper = new LambdaQueryWrapper<ResearchIdea>()
                .eq(ResearchIdea::getProjectId, projectId)
                .eq(ResearchIdea::getDeleted, 0L);
        if (hasText(keyword)) {
            wrapper.like(ResearchIdea::getTitle, keyword.trim());
        }
        wrapper.orderByDesc(ResearchIdea::getId);
        return pageQuery(ideaMapper, wrapper, pageNum, pageSize, this::toIdeaResponse);
    }

    public IdeaResponse getIdea(Long id, Long userId, String roleCode) {
        return toIdeaResponse(requireIdea(id, userId, roleCode));
    }

    public IdeaResponse createIdea(Long projectId, Long userId, String roleCode, IdeaRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        ResearchIdea idea = new ResearchIdea();
        idea.setProjectId(projectId);
        applyIdea(idea, request);
        idea.setCreatedBy(userId);
        idea.setUpdatedBy(userId);
        ideaMapper.insert(idea);
        auditService.record(userId, "RESEARCH_IDEA_CREATE", "RESEARCH_IDEA", idea.getId(),
                Map.of("title", idea.getTitle()));
        return toIdeaResponse(ideaMapper.selectById(idea.getId()));
    }

    public IdeaResponse updateIdea(Long id, Long userId, String roleCode, IdeaRequest request) {
        requireIdea(id, userId, roleCode);
        ResearchIdea patch = new ResearchIdea();
        patch.setId(id);
        applyIdea(patch, request);
        patch.setUpdatedBy(userId);
        ideaMapper.updateById(patch);
        auditService.record(userId, "RESEARCH_IDEA_UPDATE", "RESEARCH_IDEA", id,
                Map.of("title", patch.getTitle()));
        return toIdeaResponse(ideaMapper.selectById(id));
    }

    public void deleteIdea(Long id, Long userId, String roleCode) {
        requireIdea(id, userId, roleCode);
        ResearchIdea patch = new ResearchIdea();
        patch.setId(id);
        patch.setDeleted(id);
        patch.setUpdatedBy(userId);
        ideaMapper.updateById(patch);
        auditService.record(userId, "RESEARCH_IDEA_DELETE", "RESEARCH_IDEA", id, null);
    }

    private void applyIdea(ResearchIdea idea, IdeaRequest request) {
        idea.setTitle(request.title().trim());
        idea.setContent(request.content().trim());
        idea.setStatus(normalizeEnum(request.status(), IDEA_STATUSES, "DRAFT", "想法状态"));
        idea.setPriority(normalizePriority(request.priority()));
        idea.setProgress(request.progress());
        idea.setTags(toJsonArray(request.tags()));
        idea.setLinkedKnowledgeIds(toJsonArray(request.linkedKnowledgeIds()));
    }

    private ResearchIdea requireIdea(Long id, Long userId, String roleCode) {
        return requireAccessible(ideaMapper, id, userId, roleCode, ResearchIdea::getProjectId,
                ResearchIdea::getDeleted, "科研想法不存在或已删除");
    }

    private IdeaResponse toIdeaResponse(ResearchIdea idea) {
        return new IdeaResponse(idea.getId(), idea.getProjectId(), idea.getTitle(), idea.getContent(),
                idea.getStatus(), idea.getPriority(), idea.getProgress(), toStringList(idea.getTags()),
                toLongList(idea.getLinkedKnowledgeIds()), idea.getCreatedAt(), idea.getUpdatedAt());
    }

    // -----------------------------------------------------------------------
    // 数据集
    // -----------------------------------------------------------------------

    public PageResult<DatasetResponse> listDatasets(Long projectId, Long userId, String roleCode,
                                                    String keyword, int pageNum, int pageSize) {
        accessGuard.require(projectId, userId, roleCode);
        LambdaQueryWrapper<ResearchDataset> wrapper = new LambdaQueryWrapper<ResearchDataset>()
                .eq(ResearchDataset::getProjectId, projectId)
                .eq(ResearchDataset::getDeleted, 0L);
        if (hasText(keyword)) {
            wrapper.like(ResearchDataset::getName, keyword.trim());
        }
        wrapper.orderByDesc(ResearchDataset::getId);
        return pageQuery(datasetMapper, wrapper, pageNum, pageSize, this::toDatasetResponse);
    }

    public DatasetResponse getDataset(Long id, Long userId, String roleCode) {
        return toDatasetResponse(requireDataset(id, userId, roleCode));
    }

    public DatasetResponse createDataset(Long projectId, Long userId, String roleCode, DatasetRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        ResearchDataset dataset = new ResearchDataset();
        dataset.setProjectId(projectId);
        applyDataset(dataset, request);
        dataset.setCreatedBy(userId);
        dataset.setUpdatedBy(userId);
        datasetMapper.insert(dataset);
        auditService.record(userId, "RESEARCH_DATASET_CREATE", "RESEARCH_DATASET", dataset.getId(),
                Map.of("name", dataset.getName()));
        return toDatasetResponse(datasetMapper.selectById(dataset.getId()));
    }

    public DatasetResponse updateDataset(Long id, Long userId, String roleCode, DatasetRequest request) {
        requireDataset(id, userId, roleCode);
        ResearchDataset patch = new ResearchDataset();
        patch.setId(id);
        applyDataset(patch, request);
        patch.setUpdatedBy(userId);
        datasetMapper.updateById(patch);
        auditService.record(userId, "RESEARCH_DATASET_UPDATE", "RESEARCH_DATASET", id,
                Map.of("name", patch.getName()));
        return toDatasetResponse(datasetMapper.selectById(id));
    }

    public void deleteDataset(Long id, Long userId, String roleCode) {
        requireDataset(id, userId, roleCode);
        ResearchDataset patch = new ResearchDataset();
        patch.setId(id);
        patch.setDeleted(id);
        patch.setUpdatedBy(userId);
        datasetMapper.updateById(patch);
        auditService.record(userId, "RESEARCH_DATASET_DELETE", "RESEARCH_DATASET", id, null);
    }

    private void applyDataset(ResearchDataset dataset, DatasetRequest request) {
        dataset.setName(request.name().trim());
        dataset.setSource(trimOrNull(request.source()));
        dataset.setDescription(trimOrNull(request.description()));
        dataset.setDomain(trimOrNull(request.domain()));
        dataset.setScale(trimOrNull(request.scale()));
        dataset.setDataType(trimOrNull(request.dataType()));
        dataset.setTaskType(trimOrNull(request.taskType()));
        dataset.setMetrics(trimOrNull(request.metrics()));
        dataset.setDownloadUrl(trimOrNull(request.downloadUrl()));
        dataset.setUsageTerms(trimOrNull(request.usageTerms()));
        dataset.setPaperIds(toJsonArray(request.paperIds()));
        dataset.setVisibility(normalizeEnum(request.visibility(), VISIBILITIES, "PRIVATE", "可见范围"));
    }

    private ResearchDataset requireDataset(Long id, Long userId, String roleCode) {
        return requireAccessible(datasetMapper, id, userId, roleCode, ResearchDataset::getProjectId,
                ResearchDataset::getDeleted, "数据集不存在或已删除");
    }

    private DatasetResponse toDatasetResponse(ResearchDataset dataset) {
        return new DatasetResponse(dataset.getId(), dataset.getProjectId(), dataset.getName(),
                dataset.getSource(), dataset.getDescription(), dataset.getDomain(), dataset.getScale(),
                dataset.getDataType(), dataset.getTaskType(), dataset.getMetrics(), dataset.getDownloadUrl(),
                dataset.getUsageTerms(), toLongList(dataset.getPaperIds()), dataset.getVisibility(),
                dataset.getCreatedAt(), dataset.getUpdatedAt());
    }

    // -----------------------------------------------------------------------
    // 模型与算法
    // -----------------------------------------------------------------------

    public PageResult<ModelResponse> listModels(Long projectId, Long userId, String roleCode,
                                                String keyword, int pageNum, int pageSize) {
        accessGuard.require(projectId, userId, roleCode);
        LambdaQueryWrapper<ResearchModel> wrapper = new LambdaQueryWrapper<ResearchModel>()
                .eq(ResearchModel::getProjectId, projectId)
                .eq(ResearchModel::getDeleted, 0L);
        if (hasText(keyword)) {
            wrapper.like(ResearchModel::getName, keyword.trim());
        }
        wrapper.orderByDesc(ResearchModel::getId);
        return pageQuery(modelMapper, wrapper, pageNum, pageSize, this::toModelResponse);
    }

    public ModelResponse getModel(Long id, Long userId, String roleCode) {
        return toModelResponse(requireModel(id, userId, roleCode));
    }

    public ModelResponse createModel(Long projectId, Long userId, String roleCode, ModelRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        ResearchModel model = new ResearchModel();
        model.setProjectId(projectId);
        applyModel(model, request);
        model.setCreatedBy(userId);
        model.setUpdatedBy(userId);
        modelMapper.insert(model);
        auditService.record(userId, "RESEARCH_MODEL_CREATE", "RESEARCH_MODEL", model.getId(),
                Map.of("name", model.getName()));
        return toModelResponse(modelMapper.selectById(model.getId()));
    }

    public ModelResponse updateModel(Long id, Long userId, String roleCode, ModelRequest request) {
        requireModel(id, userId, roleCode);
        ResearchModel patch = new ResearchModel();
        patch.setId(id);
        applyModel(patch, request);
        patch.setUpdatedBy(userId);
        modelMapper.updateById(patch);
        auditService.record(userId, "RESEARCH_MODEL_UPDATE", "RESEARCH_MODEL", id,
                Map.of("name", patch.getName()));
        return toModelResponse(modelMapper.selectById(id));
    }

    public void deleteModel(Long id, Long userId, String roleCode) {
        requireModel(id, userId, roleCode);
        ResearchModel patch = new ResearchModel();
        patch.setId(id);
        patch.setDeleted(id);
        patch.setUpdatedBy(userId);
        modelMapper.updateById(patch);
        auditService.record(userId, "RESEARCH_MODEL_DELETE", "RESEARCH_MODEL", id, null);
    }

    private void applyModel(ResearchModel model, ModelRequest request) {
        model.setName(request.name().trim());
        model.setCategory(trimOrNull(request.category()));
        model.setPrinciple(trimOrNull(request.principle()));
        model.setArchitecture(trimOrNull(request.architecture()));
        model.setPros(trimOrNull(request.pros()));
        model.setCons(trimOrNull(request.cons()));
        model.setApplicableTasks(trimOrNull(request.applicableTasks()));
        model.setVersions(trimOrNull(request.versions()));
        model.setExperimentResults(trimOrNull(request.experimentResults()));
        model.setPaperIds(toJsonArray(request.paperIds()));
        model.setCodeUrl(trimOrNull(request.codeUrl()));
        model.setVisibility(normalizeEnum(request.visibility(), VISIBILITIES, "PRIVATE", "可见范围"));
    }

    private ResearchModel requireModel(Long id, Long userId, String roleCode) {
        return requireAccessible(modelMapper, id, userId, roleCode, ResearchModel::getProjectId,
                ResearchModel::getDeleted, "模型资产不存在或已删除");
    }

    private ModelResponse toModelResponse(ResearchModel model) {
        return new ModelResponse(model.getId(), model.getProjectId(), model.getName(), model.getCategory(),
                model.getPrinciple(), model.getArchitecture(), model.getPros(), model.getCons(),
                model.getApplicableTasks(), model.getVersions(), model.getExperimentResults(),
                toLongList(model.getPaperIds()), model.getCodeUrl(), model.getVisibility(),
                model.getCreatedAt(), model.getUpdatedAt());
    }

    // -----------------------------------------------------------------------
    // 实验记录
    // -----------------------------------------------------------------------

    public PageResult<ExperimentResponse> listExperiments(Long projectId, Long userId, String roleCode,
                                                          String keyword, int pageNum, int pageSize) {
        accessGuard.require(projectId, userId, roleCode);
        LambdaQueryWrapper<ResearchExperiment> wrapper = new LambdaQueryWrapper<ResearchExperiment>()
                .eq(ResearchExperiment::getProjectId, projectId)
                .eq(ResearchExperiment::getDeleted, 0L);
        if (hasText(keyword)) {
            wrapper.like(ResearchExperiment::getName, keyword.trim());
        }
        wrapper.orderByDesc(ResearchExperiment::getId);
        return pageQuery(experimentMapper, wrapper, pageNum, pageSize, this::toExperimentResponse);
    }

    public ExperimentResponse getExperiment(Long id, Long userId, String roleCode) {
        return toExperimentResponse(requireExperiment(id, userId, roleCode));
    }

    public ExperimentResponse createExperiment(Long projectId, Long userId, String roleCode,
                                               ExperimentRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        ResearchExperiment experiment = new ResearchExperiment();
        experiment.setProjectId(projectId);
        applyExperiment(experiment, request);
        experiment.setCreatedBy(userId);
        experiment.setUpdatedBy(userId);
        experimentMapper.insert(experiment);
        auditService.record(userId, "RESEARCH_EXPERIMENT_CREATE", "RESEARCH_EXPERIMENT", experiment.getId(),
                Map.of("name", experiment.getName()));
        return toExperimentResponse(experimentMapper.selectById(experiment.getId()));
    }

    public ExperimentResponse updateExperiment(Long id, Long userId, String roleCode,
                                               ExperimentRequest request) {
        requireExperiment(id, userId, roleCode);
        ResearchExperiment patch = new ResearchExperiment();
        patch.setId(id);
        applyExperiment(patch, request);
        patch.setUpdatedBy(userId);
        experimentMapper.updateById(patch);
        auditService.record(userId, "RESEARCH_EXPERIMENT_UPDATE", "RESEARCH_EXPERIMENT", id,
                Map.of("name", patch.getName()));
        return toExperimentResponse(experimentMapper.selectById(id));
    }

    public void deleteExperiment(Long id, Long userId, String roleCode) {
        requireExperiment(id, userId, roleCode);
        ResearchExperiment patch = new ResearchExperiment();
        patch.setId(id);
        patch.setDeleted(id);
        patch.setUpdatedBy(userId);
        experimentMapper.updateById(patch);
        auditService.record(userId, "RESEARCH_EXPERIMENT_DELETE", "RESEARCH_EXPERIMENT", id, null);
    }

    private void applyExperiment(ResearchExperiment experiment, ExperimentRequest request) {
        experiment.setName(request.name().trim());
        experiment.setObjective(trimOrNull(request.objective()));
        experiment.setMethod(trimOrNull(request.method()));
        experiment.setModelName(trimOrNull(request.modelName()));
        experiment.setDatasetName(trimOrNull(request.datasetName()));
        experiment.setParams(trimOrNull(request.params()));
        experiment.setMetrics(trimOrNull(request.metrics()));
        experiment.setComparisons(trimOrNull(request.comparisons()));
        experiment.setAblations(trimOrNull(request.ablations()));
        experiment.setResultSummary(trimOrNull(request.resultSummary()));
        experiment.setPaperId(request.paperId());
        experiment.setStatus(normalizeEnum(request.status(), EXPERIMENT_STATUSES, "PLANNED", "实验状态"));
        experiment.setStartedAt(request.startedAt());
        experiment.setFinishedAt(request.finishedAt());
    }

    private ResearchExperiment requireExperiment(Long id, Long userId, String roleCode) {
        return requireAccessible(experimentMapper, id, userId, roleCode, ResearchExperiment::getProjectId,
                ResearchExperiment::getDeleted, "实验记录不存在或已删除");
    }

    private ExperimentResponse toExperimentResponse(ResearchExperiment experiment) {
        return new ExperimentResponse(experiment.getId(), experiment.getProjectId(), experiment.getName(),
                experiment.getObjective(), experiment.getMethod(), experiment.getModelName(),
                experiment.getDatasetName(), experiment.getParams(), experiment.getMetrics(),
                experiment.getComparisons(), experiment.getAblations(), experiment.getResultSummary(),
                experiment.getPaperId(), experiment.getStatus(), experiment.getStartedAt(),
                experiment.getFinishedAt(), experiment.getCreatedAt(), experiment.getUpdatedAt());
    }

    // -----------------------------------------------------------------------
    // 科研成果
    // -----------------------------------------------------------------------

    public PageResult<AchievementResponse> listAchievements(Long projectId, Long userId, String roleCode,
                                                            String keyword, int pageNum, int pageSize) {
        accessGuard.require(projectId, userId, roleCode);
        LambdaQueryWrapper<ResearchAchievement> wrapper = new LambdaQueryWrapper<ResearchAchievement>()
                .eq(ResearchAchievement::getProjectId, projectId)
                .eq(ResearchAchievement::getDeleted, 0L);
        if (hasText(keyword)) {
            wrapper.like(ResearchAchievement::getTitle, keyword.trim());
        }
        wrapper.orderByDesc(ResearchAchievement::getId);
        return pageQuery(achievementMapper, wrapper, pageNum, pageSize, this::toAchievementResponse);
    }

    public AchievementResponse getAchievement(Long id, Long userId, String roleCode) {
        return toAchievementResponse(requireAchievement(id, userId, roleCode));
    }

    public AchievementResponse createAchievement(Long projectId, Long userId, String roleCode,
                                                 AchievementRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        ResearchAchievement achievement = new ResearchAchievement();
        achievement.setProjectId(projectId);
        applyAchievement(achievement, request);
        achievement.setCreatedBy(userId);
        achievement.setUpdatedBy(userId);
        achievementMapper.insert(achievement);
        auditService.record(userId, "RESEARCH_ACHIEVEMENT_CREATE", "RESEARCH_ACHIEVEMENT",
                achievement.getId(), Map.of("title", achievement.getTitle()));
        return toAchievementResponse(achievementMapper.selectById(achievement.getId()));
    }

    public AchievementResponse updateAchievement(Long id, Long userId, String roleCode,
                                                 AchievementRequest request) {
        requireAchievement(id, userId, roleCode);
        ResearchAchievement patch = new ResearchAchievement();
        patch.setId(id);
        applyAchievement(patch, request);
        patch.setUpdatedBy(userId);
        achievementMapper.updateById(patch);
        auditService.record(userId, "RESEARCH_ACHIEVEMENT_UPDATE", "RESEARCH_ACHIEVEMENT", id,
                Map.of("title", patch.getTitle()));
        return toAchievementResponse(achievementMapper.selectById(id));
    }

    public void deleteAchievement(Long id, Long userId, String roleCode) {
        requireAchievement(id, userId, roleCode);
        ResearchAchievement patch = new ResearchAchievement();
        patch.setId(id);
        patch.setDeleted(id);
        patch.setUpdatedBy(userId);
        achievementMapper.updateById(patch);
        auditService.record(userId, "RESEARCH_ACHIEVEMENT_DELETE", "RESEARCH_ACHIEVEMENT", id, null);
    }

    private void applyAchievement(ResearchAchievement achievement, AchievementRequest request) {
        achievement.setTitle(request.title().trim());
        achievement.setAchievementType(normalizeEnum(request.achievementType(), ACHIEVEMENT_TYPES,
                "PAPER", "成果类型"));
        achievement.setStatus(normalizeEnum(request.status(), ACHIEVEMENT_STATUSES,
                "IN_PROGRESS", "成果状态"));
        achievement.setAchievedAt(request.achievedAt());
        achievement.setVenue(trimOrNull(request.venue()));
        achievement.setAuthorOrder(trimOrNull(request.authorOrder()));
        achievement.setProofUrl(trimOrNull(request.proofUrl()));
        achievement.setDescription(trimOrNull(request.description()));
        achievement.setPublicVisible(normalizeFlag(request.publicVisible()));
    }

    private ResearchAchievement requireAchievement(Long id, Long userId, String roleCode) {
        return requireAccessible(achievementMapper, id, userId, roleCode,
                ResearchAchievement::getProjectId, ResearchAchievement::getDeleted,
                "科研成果不存在或已删除");
    }

    private AchievementResponse toAchievementResponse(ResearchAchievement achievement) {
        return new AchievementResponse(achievement.getId(), achievement.getProjectId(), achievement.getTitle(),
                achievement.getAchievementType(), achievement.getStatus(), achievement.getAchievedAt(),
                achievement.getVenue(), achievement.getAuthorOrder(), achievement.getProofUrl(),
                achievement.getDescription(), achievement.getPublicVisible(),
                achievement.getCreatedAt(), achievement.getUpdatedAt());
    }

    // -----------------------------------------------------------------------
    // 公共逻辑：分页、归属校验、枚举与 JSON 转换
    // -----------------------------------------------------------------------

    private <T, R> PageResult<R> pageQuery(BaseMapper<T> mapper, LambdaQueryWrapper<T> wrapper,
                                           int pageNum, int pageSize, Function<T, R> converter) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<T> page = mapper.selectPage(new Page<T>(safePageNum, safePageSize), wrapper);
        List<R> records = page.getRecords().stream().map(converter).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    /**
     * 按 id 取资源并校验项目归属：不存在或已软删一律 404，项目越权由 accessGuard 抛 403。
     */
    private <T> T requireAccessible(BaseMapper<T> mapper, Long id, Long userId, String roleCode,
                                    Function<T, Long> projectIdGetter, Function<T, Long> deletedGetter,
                                    String notFoundMessage) {
        T record = mapper.selectById(id);
        if (record == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, notFoundMessage);
        }
        Long deleted = deletedGetter.apply(record);
        if (deleted != null && deleted != 0L) {
            throw new BusinessException(ResultCode.NOT_FOUND, notFoundMessage);
        }
        accessGuard.require(projectIdGetter.apply(record), userId, roleCode);
        return record;
    }

    private String normalizeEnum(String raw, Set<String> allowed, String defaultValue, String label) {
        if (!hasText(raw)) {
            return defaultValue;
        }
        String upper = raw.trim().toUpperCase();
        if (!allowed.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的" + label + "：" + raw);
        }
        return upper;
    }

    /** 优先级不限定取值，只做去空格与长度保护，默认 MEDIUM。 */
    private String normalizePriority(String priority) {
        if (!hasText(priority)) {
            return "MEDIUM";
        }
        return priority.trim().toUpperCase();
    }

    /** public_visible 只接受 0 / 1，空值按不公开处理。 */
    private Integer normalizeFlag(Integer value) {
        if (value == null) {
            return 0;
        }
        if (value != 0 && value != 1) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "公开标记只能为 0 或 1");
        }
        return value;
    }

    private String toJsonArray(List<?> values) {
        return JsonUtils.toJson(values == null ? List.of() : values);
    }

    private List<String> toStringList(String json) {
        String[] values = JsonUtils.fromJson(json, String[].class);
        return values == null ? List.of() : Arrays.asList(values);
    }

    private List<Long> toLongList(String json) {
        Long[] values = JsonUtils.fromJson(json, Long[].class);
        return values == null ? List.of() : Arrays.asList(values);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String trimOrNull(String value) {
        return hasText(value) ? value.trim() : null;
    }
}
