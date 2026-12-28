package com.researchos.model;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.security.SecretCipher;
import com.researchos.model.dto.ModelProfileDemoResponse;
import com.researchos.model.dto.ModelProfileExportItem;
import com.researchos.model.dto.ModelProfileImportFailure;
import com.researchos.model.dto.ModelProfileImportItem;
import com.researchos.model.dto.ModelProfileImportResponse;
import com.researchos.model.dto.ModelProfileRequest;
import com.researchos.model.dto.ModelProfileResponse;
import com.researchos.model.dto.ModelProfileTestResponse;
import com.researchos.model.mapper.ModelProfileMapper;
import com.researchos.observability.ModelCallContext;
import com.researchos.project.Project;
import com.researchos.project.mapper.ProjectMapper;
import com.researchos.task.TaskService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 模型档案服务：平台共享档案 + 用户 BYOK 档案。
 * 密钥只以密文入库，返回体只给掩码；连通性测试复用现有模型客户端。
 */
@Service
public class ModelProfileService {

    private static final Set<String> PROVIDERS = Set.of("mock", "bailian", "openai-compatible");
    private static final long PLATFORM_OWNER = 0L;
    private static final String DEMO_SYSTEM = "你是 AI Research OS 的模型调用演示助手，用简洁中文回答。";
    private static final String DEMO_PROMPT = "用一句话介绍你自己，并说明你支持的模型名称。";

    private final ModelProfileMapper mapper;
    private final SecretCipher secretCipher;
    private final ModelClientFactory clientFactory;
    private final AuditService auditService;
    private final ProjectMapper projectMapper;
    private final TaskService taskService;
    private final AiPreferenceService aiPreferenceService;
    private final PlatformModelAccessService platformAccessService;

    public ModelProfileService(ModelProfileMapper mapper, SecretCipher secretCipher,
                               ModelClientFactory clientFactory, AuditService auditService,
                               ProjectMapper projectMapper, TaskService taskService,
                               AiPreferenceService aiPreferenceService,
                               PlatformModelAccessService platformAccessService) {
        this.mapper = mapper;
        this.secretCipher = secretCipher;
        this.clientFactory = clientFactory;
        this.auditService = auditService;
        this.projectMapper = projectMapper;
        this.taskService = taskService;
        this.aiPreferenceService = aiPreferenceService;
        this.platformAccessService = platformAccessService;
    }

    public List<ModelProfileResponse> list(Long userId) {
        boolean platformAllowed = platformAccessService.isAllowed(userId);
        List<ModelProfile> rows = mapper.selectList(new LambdaQueryWrapper<ModelProfile>()
                .and(wrapper -> {
                    if (platformAllowed) {
                        wrapper.eq(ModelProfile::getUserId, PLATFORM_OWNER).or()
                                .eq(ModelProfile::getUserId, userId);
                    } else {
                        wrapper.eq(ModelProfile::getUserId, userId);
                    }
                })
                .eq(ModelProfile::getDeleted, 0L)
                .orderByDesc(ModelProfile::getIsDefault)
                .orderByDesc(ModelProfile::getId));
        return rows.stream().map(this::toResponse).toList();
    }

    /**
     * 账号默认模型：仅本人档案且处于启用状态，未设置时返回 null（由平台默认兜底）。
     * 供统一模型解析器在请求未显式指定模型时使用。
     */
    public ModelProfile accountDefault(Long userId) {
        return mapper.selectOne(new LambdaQueryWrapper<ModelProfile>()
                .eq(ModelProfile::getUserId, userId)
                .eq(ModelProfile::getIsDefault, 1)
                .eq(ModelProfile::getStatus, "ACTIVE")
                .eq(ModelProfile::getDeleted, 0L)
                .last("LIMIT 1"));
    }

    /**
     * 探针使用：读取本人可见档案的解密密钥，仅用于服务端发起连通性测试或拉取模型列表。
     * 结果不写入日志、不进入响应。
     */
    public String decryptApiKey(Long userId, Long modelProfileId) {
        ModelProfile row = requireVisible(userId, modelProfileId);
        return secretCipher.decrypt(row.getApiKeyCipher());
    }

    /** 运行期解析：null 表示平台默认；非空时必须是本人或平台档案且处于启用状态。 */
    public ModelProfile requireUsable(Long userId, Long modelProfileId) {
        if (modelProfileId == null) {
            return null;
        }
        ModelProfile row = requireVisible(userId, modelProfileId);
        if (!"ACTIVE".equalsIgnoreCase(row.getStatus())) {
            throw new BusinessException(ResultCode.MODEL_PROFILE_UNAVAILABLE, "模型档案已停用");
        }
        return row;
    }

    @Transactional
    public ModelProfileResponse create(Long userId, ModelProfileRequest request) {
        validate(request, true);
        ensureNameFree(userId, request.name(), null);
        ModelProfile row = new ModelProfile();
        row.setUserId(userId);
        apply(row, request);
        row.setStatus("ACTIVE");
        row.setIsDefault(Boolean.TRUE.equals(request.isDefault()) ? 1 : 0);
        if (row.getUseForEmbedding() != null && row.getUseForEmbedding() == 1) {
            clearEmbedding(userId, null);
        }
        row.setCreatedBy(userId);
        row.setUpdatedBy(userId);
        row.setVersion(0);
        row.setDeleted(0L);
        if (row.getIsDefault() == 1) {
            clearDefault(userId, null);
        }
        try {
            mapper.insert(row);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "同名模型档案已存在");
        }
        auditService.record(userId, "MODEL_PROFILE_CREATE", "MODEL_PROFILE", row.getId(),
                Map.of("name", row.getName(), "provider", row.getProvider()));
        return toResponse(row);
    }

    @Transactional
    public ModelProfileResponse update(Long userId, Long id, ModelProfileRequest request) {
        ModelProfile row = requireOwned(userId, id);
        validate(request, false);
        ensureNameFree(userId, request.name(), id);
        apply(row, request);
        if (request.isDefault() != null) {
            row.setIsDefault(request.isDefault() ? 1 : 0);
            if (row.getIsDefault() == 1) {
                clearDefault(userId, id);
            }
        }
        if (row.getUseForEmbedding() != null && row.getUseForEmbedding() == 1) {
            clearEmbedding(userId, id);
        }
        row.setUpdatedBy(userId);
        try {
            mapper.updateById(row);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "同名模型档案已存在");
        }
        auditService.record(userId, "MODEL_PROFILE_UPDATE", "MODEL_PROFILE", id,
                Map.of("name", row.getName(), "provider", row.getProvider()));
        return toResponse(row);
    }

    @Transactional
    public void delete(Long userId, Long id) {
        ModelProfile row = requireOwned(userId, id);
        if (row.getUserId() != null && row.getUserId() == PLATFORM_OWNER) {
            throw new BusinessException(ResultCode.FORBIDDEN, "平台共享档案不允许用户删除");
        }
        int updated = mapper.update(null, new LambdaUpdateWrapper<ModelProfile>()
                .eq(ModelProfile::getId, id)
                .eq(ModelProfile::getUserId, userId)
                .eq(ModelProfile::getDeleted, 0L)
                .setSql("deleted = id"));
        if (updated == 0) {
            throw new BusinessException(ResultCode.NOT_FOUND, "模型档案不存在");
        }
        auditService.record(userId, "MODEL_PROFILE_DELETE", "MODEL_PROFILE", id,
                Map.of("name", row.getName()));
    }

    @Transactional
    public ModelProfileTestResponse test(Long userId, Long id) {
        ModelProfile row = requireVisible(userId, id);
        long startedAt = System.currentTimeMillis();
        try {
            ModelCallContext.open(userId, null, null, "PROFILE_TEST");
            ModelClient client = clientFactory.create(row);
            String reply = client.complete("你是连通性测试助手，只回复 OK。", "ping");
            long latency = System.currentTimeMillis() - startedAt;
            touch(userId, id, latency);
            // 本人真实档案测试通过后自动解除演示模式；用户手动开启时保持不变
            boolean demoModeDisabled = row.getUserId() != null && row.getUserId().equals(userId)
                    && !"mock".equalsIgnoreCase(row.getProvider())
                    && row.getApiKeyCipher() != null
                    && aiPreferenceService.autoRelease(userId);
            auditService.record(userId, "MODEL_PROFILE_TEST", "MODEL_PROFILE", id,
                    Map.of("success", true, "latencyMs", latency,
                            "demoModeDisabled", demoModeDisabled));
            return new ModelProfileTestResponse(id, true, latency, row.getModelName(),
                    reply == null ? "" : reply.substring(0, Math.min(reply.length(), 120)),
                    demoModeDisabled);
        } catch (RuntimeException ex) {
            touch(userId, id, System.currentTimeMillis() - startedAt);
            auditService.record(userId, "MODEL_PROFILE_TEST", "MODEL_PROFILE", id,
                    Map.of("success", false, "error", String.valueOf(ex.getMessage())));
            throw new BusinessException(ResultCode.MODEL_PROFILE_UNAVAILABLE,
                    "模型档案不可用：" + ex.getMessage());
        } finally {
            ModelCallContext.clear();
        }
    }

    /**
     * 调用演示：用本人档案真实发起一次对话调用，返回回答、模型与耗时。
     * 只允许自有档案（平台共享档案不参与），避免借用平台密钥刷调用。
     */
    public ModelProfileDemoResponse demo(Long userId, Long id, String prompt) {
        ModelProfile row = requireOwned(userId, id);
        if (!"ACTIVE".equalsIgnoreCase(row.getStatus())) {
            throw new BusinessException(ResultCode.MODEL_PROFILE_UNAVAILABLE, "模型档案已停用");
        }
        String question = prompt == null || prompt.isBlank() ? DEMO_PROMPT : prompt.trim();
        long startedAt = System.currentTimeMillis();
        try {
            ModelCallContext.open(userId, null, null, "PROFILE_DEMO");
            ModelClient client = clientFactory.create(row);
            String reply = client.complete(DEMO_SYSTEM, question);
            long latency = System.currentTimeMillis() - startedAt;
            String answer = reply == null ? "" : reply;
            touch(userId, id, latency);
            auditService.record(userId, "MODEL_PROFILE_DEMO", "MODEL_PROFILE", id,
                    Map.of("success", true, "modelName", row.getModelName(), "latencyMs", latency));
            return new ModelProfileDemoResponse(id, row.getProvider(), row.getModelName(), latency,
                    answer, estimateTokens(question), estimateTokens(answer));
        } catch (RuntimeException ex) {
            touch(userId, id, System.currentTimeMillis() - startedAt);
            auditService.record(userId, "MODEL_PROFILE_DEMO", "MODEL_PROFILE", id,
                    Map.of("success", false, "error", String.valueOf(ex.getMessage())));
            throw new BusinessException(ResultCode.MODEL_PROFILE_UNAVAILABLE,
                    "模型调用失败：" + ex.getMessage());
        } finally {
            ModelCallContext.clear();
        }
    }

    /** 演示用 token 估算：沿用项目内按字符折算的口径 */
    private int estimateTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return (int) Math.ceil(text.length() / 1.6);
    }

    private void touch(Long userId, Long id, long latencyMs) {
        mapper.update(null, new LambdaUpdateWrapper<ModelProfile>()
                .eq(ModelProfile::getId, id)
                .eq(ModelProfile::getDeleted, 0L)
                .set(ModelProfile::getLastTestedAt, LocalDateTime.now())
                .set(ModelProfile::getLastLatencyMs, latencyMs)
                .set(ModelProfile::getUpdatedBy, userId));
    }

    private void clearDefault(Long userId, Long exceptId) {
        mapper.update(null, new LambdaUpdateWrapper<ModelProfile>()
                .eq(ModelProfile::getUserId, userId)
                .eq(ModelProfile::getDeleted, 0L)
                .ne(exceptId != null, ModelProfile::getId, exceptId)
                .set(ModelProfile::getIsDefault, 0));
    }

    /** 同一用户只允许一条档案用作向量来源 */
    private void clearEmbedding(Long userId, Long exceptId) {
        mapper.update(null, new LambdaUpdateWrapper<ModelProfile>()
                .eq(ModelProfile::getUserId, userId)
                .eq(ModelProfile::getDeleted, 0L)
                .ne(exceptId != null, ModelProfile::getId, exceptId)
                .set(ModelProfile::getUseForEmbedding, 0));
    }

    /** 账号级默认模型：设置后新会话自动选择该档案 */
    @Transactional
    public ModelProfileResponse setDefault(Long userId, Long id) {
        ModelProfile row = requireOwned(userId, id);
        if (!"ACTIVE".equalsIgnoreCase(row.getStatus())) {
            throw new BusinessException(ResultCode.MODEL_PROFILE_UNAVAILABLE, "模型档案已停用");
        }
        clearDefault(userId, id);
        mapper.update(null, new LambdaUpdateWrapper<ModelProfile>()
                .eq(ModelProfile::getId, id)
                .eq(ModelProfile::getUserId, userId)
                .eq(ModelProfile::getDeleted, 0L)
                .set(ModelProfile::getIsDefault, 1));
        row.setIsDefault(1);
        auditService.record(userId, "MODEL_PROFILE_SET_DEFAULT", "MODEL_PROFILE", id,
                Map.of("name", row.getName()));
        return toResponse(row);
    }

    /** 取消默认：回到平台默认模型 */
    @Transactional
    public void clearUserDefault(Long userId) {
        clearDefault(userId, null);
        auditService.record(userId, "MODEL_PROFILE_CLEAR_DEFAULT", "MODEL_PROFILE", null,
                Map.of("userId", userId));
    }

    /**
     * 启用/停用档案：停用后不再出现在切换面板；停用时自动取消默认。
     * 无 Key 的导入档案必须先补填 Key 才能启用。
     */
    @Transactional
    public ModelProfileResponse updateStatus(Long userId, Long id, String status) {
        ModelProfile row = requireOwned(userId, id);
        String normalized = status == null ? "" : status.trim().toUpperCase();
        if (!"ACTIVE".equals(normalized) && !"DISABLED".equals(normalized)) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    "状态仅支持 ACTIVE / DISABLED");
        }
        if ("ACTIVE".equals(normalized) && !"mock".equalsIgnoreCase(row.getProvider())
                && row.getApiKeyCipher() == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "该档案未配置 API Key，请编辑后再启用");
        }
        LambdaUpdateWrapper<ModelProfile> update = new LambdaUpdateWrapper<ModelProfile>()
                .eq(ModelProfile::getId, id)
                .eq(ModelProfile::getUserId, userId)
                .eq(ModelProfile::getDeleted, 0L)
                .set(ModelProfile::getStatus, normalized)
                .set(ModelProfile::getUpdatedBy, userId);
        if ("DISABLED".equals(normalized)) {
            update.set(ModelProfile::getIsDefault, 0);
            row.setIsDefault(0);
        }
        mapper.update(null, update);
        row.setStatus(normalized);
        auditService.record(userId, "MODEL_PROFILE_STATUS", "MODEL_PROFILE", id,
                Map.of("status", normalized));
        return toResponse(row);
    }

    /** 复制档案：复制配置与已存密钥，名称自动追加副本后缀，不复制默认与向量来源标记 */
    @Transactional
    public ModelProfileResponse duplicate(Long userId, Long id) {
        ModelProfile source = requireOwned(userId, id);
        ModelProfile copy = new ModelProfile();
        copy.setUserId(userId);
        copy.setName(uniqueCopyName(userId, source.getName()));
        copy.setProvider(source.getProvider());
        copy.setBaseUrl(source.getBaseUrl());
        copy.setModelName(source.getModelName());
        copy.setContextLength(source.getContextLength());
        copy.setMaxTokens(source.getMaxTokens());
        copy.setCapabilityTags(source.getCapabilityTags());
        copy.setApiKeyCipher(source.getApiKeyCipher());
        copy.setApiKeyMask(source.getApiKeyMask());
        copy.setInputPriceMicros(source.getInputPriceMicros());
        copy.setOutputPriceMicros(source.getOutputPriceMicros());
        copy.setEmbeddingModelName(source.getEmbeddingModelName());
        copy.setEmbeddingDim(source.getEmbeddingDim());
        copy.setUseForEmbedding(0);
        copy.setIsDefault(0);
        copy.setStatus(source.getStatus() == null ? "ACTIVE" : source.getStatus());
        copy.setCreatedBy(userId);
        copy.setUpdatedBy(userId);
        copy.setVersion(0);
        copy.setDeleted(0L);
        try {
            mapper.insert(copy);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "同名模型档案已存在");
        }
        auditService.record(userId, "MODEL_PROFILE_DUPLICATE", "MODEL_PROFILE", copy.getId(),
                Map.of("sourceId", id, "name", copy.getName()));
        return toResponse(copy);
    }

    /** 导出当前用户的档案配置，不含密钥、掩码、默认与状态 */
    public List<ModelProfileExportItem> export(Long userId) {
        return mapper.selectList(new LambdaQueryWrapper<ModelProfile>()
                        .eq(ModelProfile::getUserId, userId)
                        .eq(ModelProfile::getDeleted, 0L)
                        .orderByDesc(ModelProfile::getId))
                .stream()
                .map(row -> new ModelProfileExportItem(row.getName(), row.getProvider(),
                        row.getBaseUrl(), row.getModelName(), row.getContextLength(),
                        row.getMaxTokens(), row.getCapabilityTags(),
                        row.getInputPriceMicros(), row.getOutputPriceMicros()))
                .toList();
    }

    /**
     * 批量导入：逐行校验并落库，单行失败不影响其他行。
     * 无 Key 的非 mock 档案以 DISABLED 状态保存，补填 Key 后可启用。
     */
    @Transactional
    public ModelProfileImportResponse importProfiles(Long userId,
                                                      List<ModelProfileImportItem> items) {
        int created = 0;
        List<ModelProfileImportFailure> failed = new ArrayList<>();
        Set<String> names = new HashSet<>();
        mapper.selectList(new LambdaQueryWrapper<ModelProfile>()
                        .eq(ModelProfile::getUserId, userId)
                        .eq(ModelProfile::getDeleted, 0L))
                .forEach(row -> names.add(row.getName()));
        for (int index = 0; index < items.size(); index++) {
            ModelProfileImportItem item = items.get(index);
            try {
                ModelProfile row = buildImported(userId, item, names);
                mapper.insert(row);
                names.add(row.getName());
                created++;
            } catch (BusinessException ex) {
                failed.add(new ModelProfileImportFailure(index + 1,
                        item == null ? null : item.name(), ex.getMessage()));
            } catch (DuplicateKeyException ex) {
                failed.add(new ModelProfileImportFailure(index + 1,
                        item == null ? null : item.name(), "同名模型档案已存在"));
            } catch (RuntimeException ex) {
                failed.add(new ModelProfileImportFailure(index + 1,
                        item == null ? null : item.name(), "导入失败：" + ex.getMessage()));
            }
        }
        auditService.record(userId, "MODEL_PROFILE_IMPORT", "MODEL_PROFILE", null,
                Map.of("created", created, "failed", failed.size()));
        return new ModelProfileImportResponse(created, failed);
    }

    private ModelProfile buildImported(Long userId, ModelProfileImportItem item,
                                       Set<String> names) {
        if (item == null) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "导入行为空");
        }
        String name = trim(item.name());
        if (name.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "缺少模型展示名称");
        }
        requireMaxLength(name, 64, "模型展示名称");
        if (names.contains(name)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "同名模型档案已存在");
        }
        String provider = trim(item.provider()).toLowerCase();
        if (!PROVIDERS.contains(provider)) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    "provider 仅支持 mock / bailian / openai-compatible");
        }
        String modelName = trim(item.modelName());
        if (modelName.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "缺少模型 ID");
        }
        requireMaxLength(modelName, 128, "模型 ID");
        String baseUrl = trim(item.baseUrl());
        requireMaxLength(baseUrl, 500, "BaseURL");
        if (!"mock".equals(provider)
                && !baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    "非 mock 档案必须填写 http(s) 开头的 BaseURL");
        }
        if (item.contextLength() != null
                && (item.contextLength() < 1 || item.contextLength() > 10_000_000)) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    "上下文长度需在 1-10000000 之间");
        }
        if (item.maxTokens() != null
                && (item.maxTokens() < 1 || item.maxTokens() > 1_000_000)) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    "输出上限需在 1-1000000 之间");
        }
        String tags = trim(item.capabilityTags());
        requireMaxLength(tags, 255, "能力标签");
        long inputPrice = item.inputPricePer1k() == null ? 0L : item.inputPricePer1k();
        long outputPrice = item.outputPricePer1k() == null ? 0L : item.outputPricePer1k();
        if (inputPrice < 0 || outputPrice < 0) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "价格不能为负数");
        }

        ModelProfile row = new ModelProfile();
        row.setUserId(userId);
        row.setName(name);
        row.setProvider(provider);
        row.setBaseUrl(baseUrl);
        row.setModelName(modelName);
        row.setContextLength(item.contextLength());
        row.setMaxTokens(item.maxTokens());
        row.setCapabilityTags(tags.isEmpty() ? null : tags);
        row.setInputPriceMicros(inputPrice);
        row.setOutputPriceMicros(outputPrice);
        row.setUseForEmbedding(0);
        row.setIsDefault(0);
        String apiKey = trim(item.apiKey());
        if (!apiKey.isEmpty()) {
            row.setApiKeyCipher(secretCipher.encrypt(apiKey));
            row.setApiKeyMask(secretCipher.mask(apiKey));
            row.setStatus("ACTIVE");
        } else {
            row.setStatus("mock".equals(provider) ? "ACTIVE" : "DISABLED");
        }
        row.setCreatedBy(userId);
        row.setUpdatedBy(userId);
        row.setVersion(0);
        row.setDeleted(0L);
        return row;
    }

    private String uniqueCopyName(Long userId, String sourceName) {
        String base = sourceName + " 副本";
        String candidate = base;
        int index = 2;
        while (nameExists(userId, candidate)) {
            candidate = base + "(" + index + ")";
            index++;
        }
        return candidate;
    }

    private boolean nameExists(Long userId, String name) {
        Long count = mapper.selectCount(new LambdaQueryWrapper<ModelProfile>()
                .eq(ModelProfile::getUserId, userId)
                .eq(ModelProfile::getName, name)
                .eq(ModelProfile::getDeleted, 0L));
        return count != null && count > 0;
    }

    private void requireMaxLength(String value, int max, String label) {
        if (value != null && value.length() > max) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    label + "不能超过 " + max + " 个字符");
        }
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * 按档案重建向量：切换向量来源后必须重建，否则新查询向量与库内旧向量不同源。
     * 逐项目投递 EMBEDDING 任务（businessId=0 表示重建项目内全部文献）。
     */
    @Transactional
    public int rebuildVectors(Long userId, Long id) {
        ModelProfile row = requireOwned(userId, id);
        if (row.getUseForEmbedding() == null || row.getUseForEmbedding() != 1) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "该档案未启用向量能力，无法重建");
        }
        if (!"ACTIVE".equalsIgnoreCase(row.getStatus())) {
            throw new BusinessException(ResultCode.MODEL_PROFILE_UNAVAILABLE, "模型档案已停用");
        }
        List<Project> projects = projectMapper.selectList(new LambdaQueryWrapper<Project>()
                .eq(Project::getUserId, userId)
                .eq(Project::getDeleted, 0L));
        for (Project project : projects) {
            taskService.createEmbeddingTask(userId, project.getId(), null);
        }
        auditService.record(userId, "MODEL_PROFILE_REBUILD_VECTORS", "MODEL_PROFILE", id,
                Map.of("projects", projects.size()));
        return projects.size();
    }

    private void validate(ModelProfileRequest request, boolean create) {
        String provider = request.provider().trim().toLowerCase();
        if (!PROVIDERS.contains(provider)) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    "provider 仅支持 mock / bailian / openai-compatible");
        }
        if (!"mock".equals(provider)) {
            String baseUrl = request.baseUrl() == null ? "" : request.baseUrl().trim();
            if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
                throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                        "非 mock 档案必须填写 http(s) 开头的 BaseURL");
            }
            boolean noKey = request.apiKey() == null || request.apiKey().isBlank();
            if (create && noKey) {
                throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                        "非 mock 档案必须填写 API Key");
            }
        }
        if (Boolean.TRUE.equals(request.useForEmbedding())) {
            String embeddingModel = request.embeddingModelName() == null
                    ? "" : request.embeddingModelName().trim();
            if (embeddingModel.isEmpty()) {
                throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                        "用作向量来源时必须填写向量模型名");
            }
            Integer dim = request.embeddingDim();
            if (dim == null || dim < 1 || dim > 4096) {
                throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                        "向量维度必须在 1-4096 之间");
            }
        }
    }

    private void ensureNameFree(Long userId, String name, Long exceptId) {
        Long count = mapper.selectCount(new LambdaQueryWrapper<ModelProfile>()
                .eq(ModelProfile::getUserId, userId)
                .eq(ModelProfile::getName, name.trim())
                .eq(ModelProfile::getDeleted, 0L)
                .ne(exceptId != null, ModelProfile::getId, exceptId));
        if (count != null && count > 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "同名模型档案已存在");
        }
    }

    private void apply(ModelProfile row, ModelProfileRequest request) {
        row.setName(request.name().trim());
        row.setProvider(request.provider().trim().toLowerCase());
        row.setBaseUrl(request.baseUrl() == null ? "" : request.baseUrl().trim());
        row.setModelName(request.modelName().trim());
        row.setContextLength(request.contextLength());
        row.setMaxTokens(request.maxTokens());
        String capabilityTags = request.capabilityTags() == null ? "" : request.capabilityTags().trim();
        row.setCapabilityTags(capabilityTags.isEmpty() ? null : capabilityTags);
        row.setInputPriceMicros(request.inputPricePer1k() == null ? 0L : request.inputPricePer1k());
        row.setOutputPriceMicros(request.outputPricePer1k() == null ? 0L : request.outputPricePer1k());
        String embeddingModel = request.embeddingModelName() == null
                ? "" : request.embeddingModelName().trim();
        row.setEmbeddingModelName(embeddingModel.isEmpty() ? null : embeddingModel);
        row.setEmbeddingDim(request.embeddingDim());
        row.setUseForEmbedding(Boolean.TRUE.equals(request.useForEmbedding()) ? 1 : 0);
        if (request.apiKey() != null && !request.apiKey().isBlank()) {
            String apiKey = request.apiKey().trim();
            row.setApiKeyCipher(secretCipher.encrypt(apiKey));
            row.setApiKeyMask(secretCipher.mask(apiKey));
        }
    }

    private ModelProfile requireOwned(Long userId, Long id) {
        ModelProfile row = requireVisible(userId, id);
        if (row.getUserId() == null || !row.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只能维护自己的模型档案");
        }
        return row;
    }

    private ModelProfile requireVisible(Long userId, Long id) {
        ModelProfile row = mapper.selectOne(new LambdaQueryWrapper<ModelProfile>()
                .eq(ModelProfile::getId, id)
                .eq(ModelProfile::getDeleted, 0L)
                .last("LIMIT 1"));
        if (row == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "模型档案不存在");
        }
        boolean visible = row.getUserId() != null
                && (row.getUserId() == PLATFORM_OWNER || row.getUserId().equals(userId));
        if (!visible) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权访问该模型档案");
        }
        if (row.getUserId() != null && row.getUserId() == PLATFORM_OWNER
                && !platformAccessService.isAllowed(userId)) {
            throw new BusinessException(ResultCode.MODEL_PROFILE_UNAVAILABLE,
                    PlatformModelAccessService.DENIED_MESSAGE);
        }
        return row;
    }

    private ModelProfileResponse toResponse(ModelProfile row) {
        return new ModelProfileResponse(
                row.getId(),
                row.getUserId(),
                row.getUserId() != null && row.getUserId() == PLATFORM_OWNER,
                row.getName(),
                row.getProvider(),
                row.getBaseUrl(),
                row.getModelName(),
                row.getContextLength(),
                row.getMaxTokens(),
                row.getCapabilityTags(),
                row.getApiKeyMask(),
                row.getApiKeyCipher() != null,
                row.getInputPriceMicros(),
                row.getOutputPriceMicros(),
                row.getIsDefault() != null && row.getIsDefault() == 1,
                row.getEmbeddingModelName(),
                row.getEmbeddingDim(),
                row.getUseForEmbedding() != null && row.getUseForEmbedding() == 1,
                row.getStatus(),
                row.getLastTestedAt(),
                row.getLastLatencyMs(),
                row.getCreatedAt());
    }
}
