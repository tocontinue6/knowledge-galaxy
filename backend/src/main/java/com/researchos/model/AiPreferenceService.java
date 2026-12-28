package com.researchos.model;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.model.dto.AiPreferenceResponse;
import com.researchos.model.mapper.UserAiPreferenceMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * 用户 AI 偏好：演示模式（离线）/ 真实调用。
 * 未设置时的默认值由平台供应商决定：平台无真实模型（mock）默认开启，否则默认关闭。
 * manual_override=1 表示用户手动设置，自动解除规则不再覆盖用户意图。
 */
@Service
public class AiPreferenceService {

    private static final Logger log = LoggerFactory.getLogger(AiPreferenceService.class);

    private final UserAiPreferenceMapper mapper;
    private final ModelProperties modelProperties;
    private final PlatformModelAccessService platformAccessService;

    public AiPreferenceService(UserAiPreferenceMapper mapper, ModelProperties modelProperties,
                               PlatformModelAccessService platformAccessService) {
        this.mapper = mapper;
        this.modelProperties = modelProperties;
        this.platformAccessService = platformAccessService;
    }

    /** 当前是否强制离线演示 */
    public boolean demoMode(Long userId) {
        UserAiPreference row = find(userId);
        return row == null ? defaultDemoMode() : isOn(row.getDemoMode());
    }

    /** 页面展示与开关回显 */
    public AiPreferenceResponse get(Long userId) {
        UserAiPreference row = find(userId);
        boolean demoMode = row == null ? defaultDemoMode() : isOn(row.getDemoMode());
        boolean manual = row != null && isOn(row.getManualOverride());
        boolean platformAllowed = platformAccessService.isAllowed(userId);
        boolean fallback = platformAllowed && row != null && isOn(row.getFallbackEnabled());
        return new AiPreferenceResponse(demoMode, manual, fallback, platformProvider(),
                defaultDemoMode(), platformAllowed);
    }

    /** 主模型失败时是否自动回退平台模型，默认关闭；非白名单账号始终不可回退到平台 Key。 */
    public boolean fallbackEnabled(Long userId) {
        if (!platformAccessService.isAllowed(userId)) {
            return false;
        }
        UserAiPreference row = find(userId);
        return row != null && isOn(row.getFallbackEnabled());
    }

    /** 用户切换自动回退开关，不改动演示模式与手动设置标记。 */
    public AiPreferenceResponse setFallbackEnabled(Long userId, boolean enabled) {
        if (enabled && !platformAccessService.isAllowed(userId)) {
            throw new BusinessException(ResultCode.MODEL_PROFILE_UNAVAILABLE,
                    PlatformModelAccessService.DENIED_MESSAGE);
        }
        UserAiPreference row = find(userId);
        if (row == null) {
            try {
                UserAiPreference created = newPreference(userId, defaultDemoMode(), false);
                created.setFallbackEnabled(enabled ? 1 : 0);
                mapper.insert(created);
            } catch (DuplicateKeyException ex) {
                updateFallback(userId, enabled);
            }
        } else {
            updateFallback(userId, enabled);
        }
        log.info("用户 {} 自动回退开关：{}", userId, enabled ? "开启" : "关闭");
        return get(userId);
    }

    /** 用户手动切换：记录来源为手动，自动解除规则不再覆盖 */
    public AiPreferenceResponse setDemoMode(Long userId, boolean enabled) {
        UserAiPreference row = find(userId);
        if (row == null) {
            try {
                mapper.insert(newPreference(userId, enabled, true));
            } catch (DuplicateKeyException ex) {
                // 并发首次写入：唯一键兜底后改为更新
                updateDemoMode(userId, enabled, true);
            }
        } else {
            updateDemoMode(userId, enabled, true);
        }
        log.info("用户 {} 手动切换演示模式：{}", userId, enabled ? "离线演示" : "真实调用");
        return get(userId);
    }

    /**
     * 真实档案连通性测试通过后自动解除演示模式。
     * 仅在用户未手动设置时生效；返回 true 表示本次确实关闭了演示模式。
     */
    public boolean autoRelease(Long userId) {
        UserAiPreference row = find(userId);
        if (row == null) {
            if (!defaultDemoMode()) {
                return false;
            }
            try {
                mapper.insert(newPreference(userId, false, false));
            } catch (DuplicateKeyException ex) {
                updateDemoMode(userId, false, false);
            }
            log.info("用户 {} 首次配置真实模型，演示模式已自动关闭", userId);
            return true;
        }
        if (isOn(row.getManualOverride()) || !isOn(row.getDemoMode())) {
            return false;
        }
        updateDemoMode(userId, false, false);
        log.info("用户 {} 真实档案测试通过，演示模式已自动关闭", userId);
        return true;
    }

    private UserAiPreference find(Long userId) {
        return mapper.selectOne(new LambdaQueryWrapper<UserAiPreference>()
                .eq(UserAiPreference::getUserId, userId)
                .eq(UserAiPreference::getDeleted, 0L)
                .last("LIMIT 1"));
    }

    private UserAiPreference newPreference(Long userId, boolean demoMode, boolean manual) {
        UserAiPreference row = new UserAiPreference();
        row.setUserId(userId);
        row.setDemoMode(demoMode ? 1 : 0);
        row.setManualOverride(manual ? 1 : 0);
        row.setFallbackEnabled(0);
        row.setCreatedBy(userId);
        row.setUpdatedBy(userId);
        row.setVersion(0);
        row.setDeleted(0L);
        return row;
    }

    private void updateFallback(Long userId, boolean enabled) {
        mapper.update(null, new LambdaUpdateWrapper<UserAiPreference>()
                .eq(UserAiPreference::getUserId, userId)
                .eq(UserAiPreference::getDeleted, 0L)
                .set(UserAiPreference::getFallbackEnabled, enabled ? 1 : 0)
                .set(UserAiPreference::getUpdatedBy, userId));
    }

    private void updateDemoMode(Long userId, boolean demoMode, boolean manual) {
        mapper.update(null, new LambdaUpdateWrapper<UserAiPreference>()
                .eq(UserAiPreference::getUserId, userId)
                .eq(UserAiPreference::getDeleted, 0L)
                .set(UserAiPreference::getDemoMode, demoMode ? 1 : 0)
                .set(UserAiPreference::getManualOverride, manual ? 1 : 0)
                .set(UserAiPreference::getUpdatedBy, userId));
    }

    private boolean isOn(Integer value) {
        return value != null && value == 1;
    }

    private boolean defaultDemoMode() {
        return "mock".equalsIgnoreCase(platformProvider());
    }

    private String platformProvider() {
        String provider = modelProperties.getProvider();
        return provider == null || provider.isBlank() ? "mock" : provider.trim();
    }
}
