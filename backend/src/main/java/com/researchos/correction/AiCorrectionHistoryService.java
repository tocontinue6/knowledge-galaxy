package com.researchos.correction;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.util.JsonUtils;
import com.researchos.correction.dto.CorrectionHistoryResponse;
import com.researchos.correction.mapper.AiCorrectionHistoryMapper;
import com.researchos.memory.service.MemoryExtractionService;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 通用纠错历史用例：统一保存修改前后快照并返回带操作人名称的历史列表。
 */
@Service
public class AiCorrectionHistoryService {

    public static final String RESOURCE_GAP = "RESEARCH_GAP";
    public static final String RESOURCE_KNOWLEDGE = "KNOWLEDGE";

    private final AiCorrectionHistoryMapper historyMapper;
    private final SysUserMapper userMapper;
    private final MemoryExtractionService memoryExtractionService;

    public AiCorrectionHistoryService(AiCorrectionHistoryMapper historyMapper, SysUserMapper userMapper,
                                      MemoryExtractionService memoryExtractionService) {
        this.historyMapper = historyMapper;
        this.userMapper = userMapper;
        this.memoryExtractionService = memoryExtractionService;
    }

    public void record(String resourceType, Long resourceId, Long projectId,
                       Map<String, Object> before, Map<String, Object> after,
                       String note, Long operatorId) {
        AiCorrectionHistory row = new AiCorrectionHistory();
        row.setResourceType(resourceType);
        row.setResourceId(resourceId);
        row.setProjectId(projectId);
        row.setBeforeJson(JsonUtils.toJson(before));
        row.setAfterJson(JsonUtils.toJson(after));
        row.setNote(note);
        row.setOperatorId(operatorId);
        historyMapper.insert(row);
        // 纠正说明含长期规则时提炼候选记忆（规则提炼，只写候选表）
        memoryExtractionService.extractFromCorrection(operatorId, projectId, row.getId(), note);
    }

    public List<CorrectionHistoryResponse> list(String resourceType, Long resourceId) {
        List<AiCorrectionHistory> rows = historyMapper.selectList(
                new LambdaQueryWrapper<AiCorrectionHistory>()
                        .eq(AiCorrectionHistory::getResourceType, resourceType)
                        .eq(AiCorrectionHistory::getResourceId, resourceId)
                        .orderByDesc(AiCorrectionHistory::getId));
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> operatorIds = rows.stream().map(AiCorrectionHistory::getOperatorId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, String> names = new LinkedHashMap<>();
        if (!operatorIds.isEmpty()) {
            userMapper.selectList(new LambdaQueryWrapper<SysUser>().in(SysUser::getId, operatorIds))
                    .forEach(user -> names.put(user.getId(), user.getDisplayName()));
        }
        return rows.stream()
                .map(row -> new CorrectionHistoryResponse(row.getId(), toMap(row.getBeforeJson()),
                        toMap(row.getAfterJson()), row.getNote(), row.getOperatorId(),
                        names.getOrDefault(row.getOperatorId(), "未知用户"), row.getCreatedAt()))
                .toList();
    }

    private Map<String, Object> toMap(String json) {
        Map<?, ?> parsed = JsonUtils.fromJson(json, Map.class);
        if (parsed == null) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        parsed.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }
}
