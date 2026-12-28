package com.researchos.model;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 平台默认模型 API Key 访问控制：仅允许配置的演示账号邮箱使用服务端平台密钥，
 * 其他注册账号只能使用自己配置的 BYOK 模型档案。平台未配置真实模型（mock 或无 Key）时不做限制。
 */
@Service
public class PlatformModelAccessService {

    public static final String DENIED_MESSAGE =
            "平台模型 API Key 仅对演示账号开放，请先在 AI 设置中配置你自己的模型 API Key";

    private final ModelProperties properties;
    private final SysUserMapper userMapper;

    public PlatformModelAccessService(ModelProperties properties, SysUserMapper userMapper) {
        this.properties = properties;
        this.userMapper = userMapper;
    }

    /** 平台默认模型是否真实使用服务端 API Key（非 mock 且有 Key） */
    public boolean platformKeyActive() {
        String provider = properties.getProvider() == null ? "mock" : properties.getProvider().trim();
        boolean hasKey = properties.getApiKey() != null && !properties.getApiKey().isBlank();
        return !"mock".equalsIgnoreCase(provider) && hasKey;
    }

    /** 是否允许该用户使用平台默认模型与平台共享模型档案 */
    public boolean isAllowed(Long userId) {
        if (!platformKeyActive()) {
            return true;
        }
        if (userId == null) {
            return false;
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null || (user.getDeleted() != null && user.getDeleted() != 0L)) {
            return false;
        }
        if (user.getEmail() == null || user.getEmail().isBlank()) {
            return false;
        }
        return allowedEmails().contains(user.getEmail().trim().toLowerCase(Locale.ROOT));
    }

    public void requireAllowed(Long userId) {
        if (!isAllowed(userId)) {
            throw new BusinessException(ResultCode.MODEL_PROFILE_UNAVAILABLE, DENIED_MESSAGE);
        }
    }

    private Set<String> allowedEmails() {
        String raw = properties.getPlatformAllowedEmails();
        if (raw == null || raw.isBlank()) {
            return Set.of("demo@research.local");
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(item -> !item.isEmpty())
                .map(item -> item.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
    }
}
