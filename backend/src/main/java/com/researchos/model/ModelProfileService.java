package com.researchos.model;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.security.SecretCipher;
import com.researchos.model.dto.ModelProfileDemoResponse;
import com.researchos.model.dto.ModelProfileRequest;
import com.researchos.model.dto.ModelProfileResponse;
import com.researchos.model.dto.ModelProfileTestResponse;
import com.researchos.model.mapper.ModelProfileMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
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

    public ModelProfileService(ModelProfileMapper mapper, SecretCipher secretCipher,
                               ModelClientFactory clientFactory, AuditService auditService) {
        this.mapper = mapper;
        this.secretCipher = secretCipher;
        this.clientFactory = clientFactory;
        this.auditService = auditService;
    }

    public List<ModelProfileResponse> list(Long userId) {
        List<ModelProfile> rows = mapper.selectList(new LambdaQueryWrapper<ModelProfile>()
                .and(wrapper -> wrapper.eq(ModelProfile::getUserId, PLATFORM_OWNER)
                        .or().eq(ModelProfile::getUserId, userId))
                .eq(ModelProfile::getDeleted, 0L)
                .orderByDesc(ModelProfile::getIsDefault)
                .orderByDesc(ModelProfile::getId));
        return rows.stream().map(this::toResponse).toList();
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
            ModelClient client = clientFactory.create(row);
            String reply = client.complete("你是连通性测试助手，只回复 OK。", "ping");
            long latency = System.currentTimeMillis() - startedAt;
            touch(userId, id);
            auditService.record(userId, "MODEL_PROFILE_TEST", "MODEL_PROFILE", id,
                    Map.of("success", true, "latencyMs", latency));
            return new ModelProfileTestResponse(id, true, latency, row.getModelName(),
                    reply == null ? "" : reply.substring(0, Math.min(reply.length(), 120)));
        } catch (RuntimeException ex) {
            touch(userId, id);
            auditService.record(userId, "MODEL_PROFILE_TEST", "MODEL_PROFILE", id,
                    Map.of("success", false, "error", String.valueOf(ex.getMessage())));
            throw new BusinessException(ResultCode.MODEL_PROFILE_UNAVAILABLE,
                    "模型档案不可用：" + ex.getMessage());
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
            ModelClient client = clientFactory.create(row);
            String reply = client.complete(DEMO_SYSTEM, question);
            long latency = System.currentTimeMillis() - startedAt;
            String answer = reply == null ? "" : reply;
            touch(userId, id);
            auditService.record(userId, "MODEL_PROFILE_DEMO", "MODEL_PROFILE", id,
                    Map.of("success", true, "modelName", row.getModelName(), "latencyMs", latency));
            return new ModelProfileDemoResponse(id, row.getProvider(), row.getModelName(), latency,
                    answer, estimateTokens(question), estimateTokens(answer));
        } catch (RuntimeException ex) {
            touch(userId, id);
            auditService.record(userId, "MODEL_PROFILE_DEMO", "MODEL_PROFILE", id,
                    Map.of("success", false, "error", String.valueOf(ex.getMessage())));
            throw new BusinessException(ResultCode.MODEL_PROFILE_UNAVAILABLE,
                    "模型调用失败：" + ex.getMessage());
        }
    }

    /** 演示用 token 估算：沿用项目内按字符折算的口径 */
    private int estimateTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return (int) Math.ceil(text.length() / 1.6);
    }

    private void touch(Long userId, Long id) {
        mapper.update(null, new LambdaUpdateWrapper<ModelProfile>()
                .eq(ModelProfile::getId, id)
                .eq(ModelProfile::getDeleted, 0L)
                .set(ModelProfile::getLastTestedAt, LocalDateTime.now())
                .set(ModelProfile::getUpdatedBy, userId));
    }

    private void clearDefault(Long userId, Long exceptId) {
        mapper.update(null, new LambdaUpdateWrapper<ModelProfile>()
                .eq(ModelProfile::getUserId, userId)
                .eq(ModelProfile::getDeleted, 0L)
                .ne(exceptId != null, ModelProfile::getId, exceptId)
                .set(ModelProfile::getIsDefault, 0));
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
        row.setInputPriceMicros(request.inputPricePer1k() == null ? 0L : request.inputPricePer1k());
        row.setOutputPriceMicros(request.outputPricePer1k() == null ? 0L : request.outputPricePer1k());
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
                row.getApiKeyMask(),
                row.getApiKeyCipher() != null,
                row.getInputPriceMicros(),
                row.getOutputPriceMicros(),
                row.getIsDefault() != null && row.getIsDefault() == 1,
                row.getStatus(),
                row.getLastTestedAt(),
                row.getCreatedAt());
    }
}
