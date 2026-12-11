package com.researchos.agent.usage;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.agent.usage.dto.UsageEstimateRequest;
import com.researchos.agent.usage.dto.UsageEstimateResponse;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperPageMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.model.ModelProfile;
import com.researchos.model.ModelCatalogService;
import com.researchos.model.ModelProperties;
import com.researchos.model.mapper.ModelProfileMapper;
import com.researchos.project.Project;
import com.researchos.project.mapper.ProjectMapper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 用量预估：文档动作执行前给出 token 与费用，超过阈值要求二次确认。
 * 公式是估算而非计费依据：字符数按 1.6 字符/token 折算，输出上限按动作类型给定。
 */
@Service
public class UsageEstimator {

    private static final double CHARS_PER_TOKEN = 1.6;
    private static final int CHARS_PER_PAGE = 1800;
    private static final int CONTEXT_OVERHEAD_CHAT = 800;
    private static final int CONTEXT_OVERHEAD_TASK = 400;
    private static final Set<String> ACTIONS = Set.of(
            "CHAT", "SELECTION_ASK", "SUMMARIZE", "TRANSLATE", "COLLECT_LINKS");

    private final PaperMapper paperMapper;
    private final PaperPageMapper paperPageMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final ProjectMapper projectMapper;
    private final ModelProfileMapper modelProfileMapper;
    private final ModelProperties modelProperties;
    private final AgentUsageProperties usageProperties;
    private final ModelCatalogService modelCatalogService;

    public UsageEstimator(PaperMapper paperMapper, PaperPageMapper paperPageMapper,
                          ProjectPaperMapper projectPaperMapper, ProjectMapper projectMapper,
                          ModelProfileMapper modelProfileMapper, ModelProperties modelProperties,
                          AgentUsageProperties usageProperties, ModelCatalogService modelCatalogService) {
        this.paperMapper = paperMapper;
        this.paperPageMapper = paperPageMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.projectMapper = projectMapper;
        this.modelProfileMapper = modelProfileMapper;
        this.modelProperties = modelProperties;
        this.usageProperties = usageProperties;
        this.modelCatalogService = modelCatalogService;
    }

    public UsageEstimateResponse estimate(Long userId, UsageEstimateRequest request) {
        String action = normalizeAction(request.action());
        validateByAction(action, request);
        Paper paper = request.paperId() == null ? null : requireAccessiblePaper(userId, request.paperId());

        int sourceChars = resolveSourceChars(action, request, paper);
        int sourceTokens = (int) Math.ceil(sourceChars / CHARS_PER_TOKEN);
        int promptTokens;
        int completionTokens;
        switch (action) {
            case "SELECTION_ASK" -> {
                promptTokens = CONTEXT_OVERHEAD_CHAT + sourceTokens;
                completionTokens = 1000;
            }
            case "SUMMARIZE" -> {
                promptTokens = CONTEXT_OVERHEAD_TASK + sourceTokens;
                completionTokens = clamp(sourceTokens / 5, 500, 2000);
            }
            case "TRANSLATE" -> {
                promptTokens = CONTEXT_OVERHEAD_TASK + sourceTokens;
                completionTokens = (int) Math.ceil(sourceTokens * 1.2);
            }
            case "COLLECT_LINKS" -> {
                promptTokens = CONTEXT_OVERHEAD_TASK + sourceTokens;
                completionTokens = 800;
            }
            default -> {
                promptTokens = CONTEXT_OVERHEAD_CHAT + sourceTokens;
                completionTokens = 1000;
            }
        }

        ProfilePricing pricing = resolvePricing(userId, request.modelProfileId());
        long costMicros = pricing.free() ? 0L
                : (promptTokens * pricing.inputPriceMicros()
                        + completionTokens * pricing.outputPriceMicros())
                        * pricing.multiplierBp() / 10_000_000L;
        int threshold = usageProperties.getUsageThresholdTokens();
        int total = promptTokens + completionTokens;
        return new UsageEstimateResponse(
                request.paperId(),
                action,
                sourceChars,
                promptTokens,
                completionTokens,
                total,
                costMicros,
                "CNY",
                pricing.billSource(),
                threshold,
                total > threshold,
                pricing.modelName(),
                pricing.multiplierBp(),
                pricing.free());
    }

    private String normalizeAction(String raw) {
        String action = raw == null ? "" : raw.trim().toUpperCase();
        if (!ACTIONS.contains(action)) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    "action 仅支持 CHAT / SELECTION_ASK / SUMMARIZE / TRANSLATE / COLLECT_LINKS");
        }
        return action;
    }

    private void validateByAction(String action, UsageEstimateRequest request) {
        boolean needsPaper = !"CHAT".equals(action);
        if (needsPaper && request.paperId() == null) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "该动作必须指定文献");
        }
        if ("SELECTION_ASK".equals(action)) {
            String text = request.selection() == null ? null : request.selection().text();
            if (text == null || text.isBlank()) {
                throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "选区提问必须提供选中文本");
            }
        }
        if ("TRANSLATE".equals(action)
                && (request.targetLang() == null || request.targetLang().isBlank())) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "全文翻译必须指定目标语言");
        }
    }

    private int resolveSourceChars(String action, UsageEstimateRequest request, Paper paper) {
        if ("SELECTION_ASK".equals(action)) {
            return request.selection() == null || request.selection().text() == null
                    ? 0 : request.selection().text().length();
        }
        if ("CHAT".equals(action)) {
            return request.selection() == null || request.selection().text() == null
                    ? 0 : request.selection().text().length();
        }
        Long chars = paperPageMapper.sumCharCountByPaper(paper.getId());
        int sourceChars = chars == null ? 0 : chars.intValue();
        if (sourceChars <= 0) {
            int pageCount = paper.getPageCount() == null ? 0 : paper.getPageCount();
            sourceChars = Math.max(1, pageCount) * CHARS_PER_PAGE;
        }
        return sourceChars;
    }

    private Paper requireAccessiblePaper(Long userId, Long paperId) {
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献不存在或已删除");
        }
        List<Long> projectIds = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                        .eq(ProjectPaper::getPaperId, paperId)
                        .eq(ProjectPaper::getDeleted, 0L))
                .stream().map(ProjectPaper::getProjectId).distinct().toList();
        if (projectIds.isEmpty()) {
            throw new BusinessException(ResultCode.FORBIDDEN, "文献未关联任何项目");
        }
        Long owned = projectMapper.selectCount(new LambdaQueryWrapper<Project>()
                .in(Project::getId, projectIds)
                .eq(Project::getUserId, userId)
                .eq(Project::getDeleted, 0L));
        if (owned == null || owned == 0) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权访问该文献");
        }
        return paper;
    }

    private ProfilePricing resolvePricing(Long userId, Long modelProfileId) {
        if (modelProfileId == null) {
            long inputMicros = modelProperties.getInputPriceMicros();
            long outputMicros = modelProperties.getOutputPriceMicros();
            int multiplierBp = 10_000;
            boolean free = false;
            Optional<ModelCatalogService.PlatformPricing> catalog =
                    modelCatalogService.platformPricing(modelProperties.getChatModel());
            if (catalog.isPresent()) {
                inputMicros = catalog.get().inputPriceMicros();
                outputMicros = catalog.get().outputPriceMicros();
                multiplierBp = catalog.get().multiplierBp();
                free = catalog.get().free();
            }
            return new ProfilePricing(null, modelProperties.getChatModel(),
                    inputMicros, outputMicros, "PLATFORM", multiplierBp, free);
        }
        ModelProfile profile = modelProfileMapper.selectOne(new LambdaQueryWrapper<ModelProfile>()
                .eq(ModelProfile::getId, modelProfileId)
                .eq(ModelProfile::getDeleted, 0L)
                .last("LIMIT 1"));
        if (profile == null || !"ACTIVE".equalsIgnoreCase(profile.getStatus())) {
            throw new BusinessException(ResultCode.MODEL_PROFILE_UNAVAILABLE, "模型档案不存在或已停用");
        }
        boolean visible = profile.getUserId() != null
                && (profile.getUserId() == 0L || profile.getUserId().equals(userId));
        if (!visible) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权使用该模型档案");
        }
        String billSource = profile.getUserId() != null && profile.getUserId() == 0L ? "PLATFORM" : "BYOK";
        return new ProfilePricing(profile.getId(), profile.getModelName(),
                profile.getInputPriceMicros() == null ? 0L : profile.getInputPriceMicros(),
                profile.getOutputPriceMicros() == null ? 0L : profile.getOutputPriceMicros(),
                billSource, 10_000, false);
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private record ProfilePricing(Long profileId, String modelName, long inputPriceMicros,
                                  long outputPriceMicros, String billSource,
                                  int multiplierBp, boolean free) {
    }
}
