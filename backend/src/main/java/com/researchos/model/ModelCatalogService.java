package com.researchos.model;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.model.dto.ModelCatalogRequest;
import com.researchos.model.dto.ModelCatalogResponse;
import com.researchos.model.mapper.ModelCatalogMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 平台模型目录：管理员维护价格/倍率/免费标记，用户侧只读。
 * 目录按 model_name 关联平台默认模型，不参与用户模型选择。
 */
@Service
public class ModelCatalogService {

    private static final int DEFAULT_MULTIPLIER_BP = 10_000;

    private final ModelCatalogMapper mapper;
    private final AuditService auditService;
    private final ModelProperties modelProperties;

    public ModelCatalogService(ModelCatalogMapper mapper, AuditService auditService,
                               ModelProperties modelProperties) {
        this.mapper = mapper;
        this.auditService = auditService;
        this.modelProperties = modelProperties;
    }

    /** 用户侧：仅启用的目录条目，按排序号与编号升序 */
    public List<ModelCatalogResponse> listActive() {
        return mapper.selectList(new LambdaQueryWrapper<ModelCatalog>()
                        .eq(ModelCatalog::getDeleted, 0L)
                        .eq(ModelCatalog::getActive, 1)
                        .orderByAsc(ModelCatalog::getSortNo)
                        .orderByAsc(ModelCatalog::getId))
                .stream().map(this::toResponse).toList();
    }

    /** 管理端：包含停用条目 */
    public List<ModelCatalogResponse> listAll() {
        return mapper.selectList(new LambdaQueryWrapper<ModelCatalog>()
                        .eq(ModelCatalog::getDeleted, 0L)
                        .orderByAsc(ModelCatalog::getSortNo)
                        .orderByAsc(ModelCatalog::getId))
                .stream().map(this::toResponse).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public ModelCatalogResponse create(Long actorId, ModelCatalogRequest request) {
        String modelName = normalizeModelName(request.modelName());
        ensureModelNameFree(modelName, null);

        ModelCatalog row = new ModelCatalog();
        apply(row, request, modelName);
        row.setCreatedBy(actorId);
        row.setUpdatedBy(actorId);
        row.setVersion(0);
        row.setDeleted(0L);
        mapper.insert(row);

        auditService.record(actorId, "MODEL_CATALOG_CREATE", "MODEL_CATALOG", row.getId(),
                auditDetail(row));
        return toResponse(row);
    }

    @Transactional(rollbackFor = Exception.class)
    public ModelCatalogResponse update(Long actorId, Long id, ModelCatalogRequest request) {
        ModelCatalog existing = requireCatalog(id);
        String modelName = normalizeModelName(request.modelName());
        ensureModelNameFree(modelName, id);

        ModelCatalog patch = new ModelCatalog();
        patch.setId(existing.getId());
        apply(patch, request, modelName);
        patch.setUpdatedBy(actorId);
        mapper.updateById(patch);

        ModelCatalog refreshed = mapper.selectById(existing.getId());
        auditService.record(actorId, "MODEL_CATALOG_UPDATE", "MODEL_CATALOG", existing.getId(),
                auditDetail(refreshed));
        return toResponse(refreshed);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long actorId, Long id) {
        ModelCatalog existing = requireCatalog(id);
        ModelCatalog patch = new ModelCatalog();
        patch.setId(existing.getId());
        patch.setDeleted(existing.getId());
        mapper.updateById(patch);
        auditService.record(actorId, "MODEL_CATALOG_DELETE", "MODEL_CATALOG", existing.getId(),
                Map.of("modelName", existing.getModelName()));
    }

    /** 平台模型计费参数：按 model_name 命中启用条目；未命中表示沿用平台环境变量价格 */
    public Optional<PlatformPricing> platformPricing(String modelName) {
        if (modelName == null || modelName.isBlank()) {
            return Optional.empty();
        }
        List<ModelCatalog> rows = mapper.selectList(new LambdaQueryWrapper<ModelCatalog>()
                .eq(ModelCatalog::getDeleted, 0L)
                .eq(ModelCatalog::getActive, 1)
                .eq(ModelCatalog::getModelName, modelName.trim())
                .last("LIMIT 1"));
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        ModelCatalog row = rows.get(0);
        return Optional.of(new PlatformPricing(
                row.getInputPriceMicros() == null ? 0L : row.getInputPriceMicros(),
                row.getOutputPriceMicros() == null ? 0L : row.getOutputPriceMicros(),
                row.getMultiplierBp() == null ? DEFAULT_MULTIPLIER_BP : row.getMultiplierBp(),
                row.getFreeFlag() != null && row.getFreeFlag() == 1));
    }

    /** 平台模型计费参数快照：倍率为万分比，free=true 时费用记 0 */
    public record PlatformPricing(long inputPriceMicros, long outputPriceMicros,
                                  int multiplierBp, boolean free) {
    }

    private void apply(ModelCatalog row, ModelCatalogRequest request, String modelName) {
        row.setModelName(modelName);
        row.setDisplayName(request.displayName().trim());
        row.setProvider(request.provider().trim().toLowerCase());
        row.setCapabilityTags(trimToNull(request.capabilityTags()));
        row.setContextLength(request.contextLength());
        row.setInputPriceMicros(request.inputPricePer1k() == null ? 0L : request.inputPricePer1k());
        row.setOutputPriceMicros(request.outputPricePer1k() == null ? 0L : request.outputPricePer1k());
        row.setMultiplierBp(request.multiplierBp() == null
                ? DEFAULT_MULTIPLIER_BP : request.multiplierBp());
        row.setFreeFlag(Boolean.TRUE.equals(request.free()) ? 1 : 0);
        row.setActive(Boolean.FALSE.equals(request.active()) ? 0 : 1);
        row.setSortNo(request.sortNo() == null ? 0 : request.sortNo());
        row.setRemark(trimToNull(request.remark()));
    }

    private String normalizeModelName(String value) {
        String modelName = value == null ? "" : value.trim();
        if (modelName.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "缺少模型 ID");
        }
        return modelName;
    }

    private void ensureModelNameFree(String modelName, Long excludeId) {
        long count = mapper.selectCount(new LambdaQueryWrapper<ModelCatalog>()
                .eq(ModelCatalog::getDeleted, 0L)
                .eq(ModelCatalog::getModelName, modelName)
                .ne(excludeId != null, ModelCatalog::getId, excludeId));
        if (count > 0) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该模型 ID 已在目录中");
        }
    }

    private ModelCatalog requireCatalog(Long id) {
        ModelCatalog row = mapper.selectById(id);
        if (row == null || (row.getDeleted() != null && row.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "模型目录条目不存在或已删除");
        }
        return row;
    }

    private Map<String, Object> auditDetail(ModelCatalog row) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("modelName", row.getModelName());
        detail.put("multiplierBp", row.getMultiplierBp());
        detail.put("inputPricePer1k", row.getInputPriceMicros());
        detail.put("outputPricePer1k", row.getOutputPriceMicros());
        detail.put("free", row.getFreeFlag() != null && row.getFreeFlag() == 1);
        detail.put("active", row.getActive() != null && row.getActive() == 1);
        return detail;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private ModelCatalogResponse toResponse(ModelCatalog row) {
        return new ModelCatalogResponse(
                row.getId(),
                row.getModelName(),
                row.getDisplayName(),
                row.getProvider(),
                row.getCapabilityTags(),
                row.getContextLength(),
                row.getInputPriceMicros(),
                row.getOutputPriceMicros(),
                row.getMultiplierBp(),
                row.getFreeFlag() != null && row.getFreeFlag() == 1,
                isCurrentModel(row.getModelName()),
                row.getActive() != null && row.getActive() == 1,
                row.getSortNo(),
                row.getRemark(),
                row.getCreatedAt());
    }

    /** 当前平台默认模型对应的目录条目：用于模型面板展示倍率与免费标签 */
    private boolean isCurrentModel(String modelName) {
        String chatModel = modelProperties.getChatModel();
        return modelName != null && chatModel != null
                && modelName.equalsIgnoreCase(chatModel.trim());
    }
}
