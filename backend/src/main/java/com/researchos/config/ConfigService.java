package com.researchos.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.config.mapper.PlatformConfigMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 平台参数用例：按 key 读取（带兜底值）与管理员批量更新。
 * 参数值统一存字符串，数值参数在写入时做范围校验，读取时按整数解析、解析失败回落兜底值，
 * 保证参数一旦被绕过（如直接改库）也不会把业务打成不可用。
 */
@Service
public class ConfigService {

    /** 每位导师可创建的进行中小组上限 */
    public static final String KEY_MAX_PER_MENTOR = "group.max_per_mentor";
    /** 单个小组最大成员数 */
    public static final String KEY_MAX_MEMBERS = "group.max_members";
    /** 加入申请审核时限（天） */
    public static final String KEY_APPLICATION_REVIEW_DAYS = "group.application_review_days";
    /** 每月平台模型免费 token 池，0 表示不启用提示 */
    public static final String KEY_FREE_TOKENS_MONTHLY = "ai.free_tokens_monthly";

    public static final int DEFAULT_MAX_PER_MENTOR = 5;
    public static final int DEFAULT_MAX_MEMBERS = 50;
    public static final int DEFAULT_APPLICATION_REVIEW_DAYS = 7;
    public static final int DEFAULT_FREE_TOKENS_MONTHLY = 0;

    /** 数值参数的允许区间：key -> {min, max} */
    private static final Map<String, int[]> INT_RANGES = Map.of(
            KEY_MAX_PER_MENTOR, new int[]{1, 50},
            KEY_MAX_MEMBERS, new int[]{3, 500},
            KEY_APPLICATION_REVIEW_DAYS, new int[]{1, 60},
            KEY_FREE_TOKENS_MONTHLY, new int[]{0, 100_000_000});

    private final PlatformConfigMapper configMapper;
    private final AuditService auditService;

    public ConfigService(PlatformConfigMapper configMapper, AuditService auditService) {
        this.configMapper = configMapper;
        this.auditService = auditService;
    }

    /** 读取原始字符串值，未配置返回 null */
    public String get(String key) {
        PlatformConfig row = find(key);
        return row == null ? null : row.getConfigValue();
    }

    /** 读取整数参数，未配置或非法时返回兜底值 */
    public int getInt(String key, int fallback) {
        String value = get(key);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    public int maxPerMentor() {
        return getInt(KEY_MAX_PER_MENTOR, DEFAULT_MAX_PER_MENTOR);
    }

    public int maxMembers() {
        return getInt(KEY_MAX_MEMBERS, DEFAULT_MAX_MEMBERS);
    }

    public int applicationReviewDays() {
        return getInt(KEY_APPLICATION_REVIEW_DAYS, DEFAULT_APPLICATION_REVIEW_DAYS);
    }

    /** 每月平台模型免费 token 池；0 表示不启用提示 */
    public int freeTokensMonthly() {
        return getInt(KEY_FREE_TOKENS_MONTHLY, DEFAULT_FREE_TOKENS_MONTHLY);
    }

    /** 全部参数键值，按配置行 id 排序，便于前端稳定展示 */
    public Map<String, String> all() {
        Map<String, String> values = new LinkedHashMap<>();
        configMapper.selectList(new LambdaQueryWrapper<PlatformConfig>()
                        .eq(PlatformConfig::getDeleted, 0L)
                        .orderByAsc(PlatformConfig::getId))
                .forEach(row -> values.put(row.getConfigKey(), row.getConfigValue()));
        return values;
    }

    /**
     * 批量更新参数：键必须在白名单内、数值必须在允许区间内，任一不合法则整批回滚，并记录审计。
     */
    @Transactional(rollbackFor = Exception.class)
    public void update(Long actorId, Map<String, Object> values) {
        if (values == null || values.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请提供需要更新的配置项");
        }
        Map<String, Object> changes = new HashMap<>();
        values.forEach((key, raw) -> {
            int value = toInt(key, raw);
            save(key, String.valueOf(value), actorId);
            changes.put(key, value);
        });
        auditService.record(actorId, "PLATFORM_CONFIG_UPDATE", "PLATFORM_CONFIG", null, changes);
    }

    private void save(String key, String value, Long actorId) {
        PlatformConfig row = find(key);
        if (row == null) {
            PlatformConfig created = new PlatformConfig();
            created.setConfigKey(key);
            created.setConfigValue(value);
            created.setUpdatedBy(actorId);
            configMapper.insert(created);
            return;
        }
        PlatformConfig patch = new PlatformConfig();
        patch.setId(row.getId());
        patch.setConfigValue(value);
        patch.setUpdatedBy(actorId);
        configMapper.updateById(patch);
    }

    /** 解析并校验数值参数：未知 key、非整数、超范围一律 40000 */
    private int toInt(String key, Object raw) {
        int[] range = INT_RANGES.get(key);
        if (range == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的配置项：" + key);
        }
        if (raw == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "配置项 " + key + " 不能为空");
        }
        int value;
        try {
            value = Integer.parseInt(String.valueOf(raw).trim());
        } catch (NumberFormatException ex) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "配置项 " + key + " 必须是整数");
        }
        if (value < range[0] || value > range[1]) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "配置项 " + key + " 必须在 " + range[0] + "-" + range[1] + " 之间");
        }
        return value;
    }

    private PlatformConfig find(String key) {
        List<PlatformConfig> rows = configMapper.selectList(new LambdaQueryWrapper<PlatformConfig>()
                .eq(PlatformConfig::getConfigKey, key)
                .eq(PlatformConfig::getDeleted, 0L)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }
}
