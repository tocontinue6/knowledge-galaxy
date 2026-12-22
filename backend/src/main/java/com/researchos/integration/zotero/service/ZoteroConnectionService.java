package com.researchos.integration.zotero.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.integration.zotero.auth.ZoteroCredentialService;
import com.researchos.integration.zotero.auth.ZoteroOAuthService;
import com.researchos.integration.zotero.client.ZoteroWebApiClient;
import com.researchos.integration.zotero.config.ZoteroProperties;
import com.researchos.integration.zotero.dto.ZoteroAuthorizeResponse;
import com.researchos.integration.zotero.dto.ZoteroConnectionResponse;
import com.researchos.integration.zotero.dto.ZoteroConnectionsResponse;
import com.researchos.integration.zotero.entity.UserIntegration;
import com.researchos.integration.zotero.mapper.UserIntegrationMapper;
import com.researchos.integration.zotero.provider.ZoteroConnectionContext;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Zotero 文献库授权连接管理：连接列表、发起授权、保存/更新凭证、断开连接与凭证读取。
 * 凭证仅服务端解密使用，接口响应不包含明文或密文。
 */
@Service
public class ZoteroConnectionService {

    public static final String PROVIDER = "ZOTERO";
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_REVOKED = "REVOKED";
    public static final String CREDENTIAL_OAUTH = "OAUTH1";
    public static final String CREDENTIAL_API_KEY = "API_KEY";

    private final UserIntegrationMapper integrationMapper;
    private final ZoteroWebApiClient webApiClient;
    private final ZoteroCredentialService credentialService;
    private final ZoteroOAuthService oauthService;
    private final ZoteroProperties properties;
    private final Environment environment;
    private final AuditService auditService;

    public ZoteroConnectionService(UserIntegrationMapper integrationMapper,
                                   ZoteroWebApiClient webApiClient,
                                   ZoteroCredentialService credentialService,
                                   ZoteroOAuthService oauthService,
                                   ZoteroProperties properties,
                                   Environment environment,
                                   AuditService auditService) {
        this.integrationMapper = integrationMapper;
        this.webApiClient = webApiClient;
        this.credentialService = credentialService;
        this.oauthService = oauthService;
        this.properties = properties;
        this.environment = environment;
        this.auditService = auditService;
    }

    public ZoteroConnectionsResponse list(Long userId) {
        List<ZoteroConnectionResponse> connections = integrationMapper.selectList(
                        new LambdaQueryWrapper<UserIntegration>()
                                .eq(UserIntegration::getUserId, userId)
                                .eq(UserIntegration::getProvider, PROVIDER)
                                .eq(UserIntegration::getDeleted, 0L)
                                .orderByDesc(UserIntegration::getId))
                .stream().map(this::toResponse).toList();
        return new ZoteroConnectionsResponse(connections, devApiKeyAllowed());
    }

    /** 发起文献库授权连接（scene=CONNECT）；reconnectId 用于对已有连接重新授权 */
    public ZoteroAuthorizeResponse authorize(Long userId, Long reconnectId) {
        if (reconnectId != null) {
            requireOwned(userId, reconnectId);
        }
        return oauthService.begin(ZoteroOAuthService.SCENE_CONNECT, userId, reconnectId);
    }

    /** 回调完成：保存或更新 OAuth 连接（同一用户同一 Zotero 账号复用记录） */
    @Transactional(rollbackFor = Exception.class)
    public void saveOAuthConnection(Long userId, ZoteroWebApiClient.ZoteroKeyInfo info,
                                    String accessToken, String accessSecret) {
        byte[] encrypted = credentialService.encryptOAuth(accessToken, accessSecret);
        UserIntegration existing = findByExternalUser(userId, info.userId());
        if (existing != null) {
            UserIntegration patch = new UserIntegration();
            patch.setId(existing.getId());
            patch.setExternalUsername(info.username());
            patch.setCredentialType(CREDENTIAL_OAUTH);
            patch.setCredentialEncrypted(encrypted);
            patch.setPermissionScope(info.scopeSummary());
            patch.setStatus(STATUS_ACTIVE);
            integrationMapper.updateById(patch);
            auditService.record(userId, "ZOTERO_REAUTHORIZE", "USER_INTEGRATION", existing.getId(),
                    Map.of("provider", PROVIDER));
            return;
        }
        UserIntegration entity = new UserIntegration();
        entity.setUserId(userId);
        entity.setProvider(PROVIDER);
        entity.setExternalUserId(info.userId());
        entity.setExternalUsername(info.username());
        entity.setCredentialType(CREDENTIAL_OAUTH);
        entity.setCredentialEncrypted(encrypted);
        entity.setPermissionScope(info.scopeSummary());
        entity.setStatus(STATUS_ACTIVE);
        integrationMapper.insert(entity);
        auditService.record(userId, "ZOTERO_CONNECT", "USER_INTEGRATION", entity.getId(),
                Map.of("provider", PROVIDER));
    }

    /** 开发/测试期手动 API Key 连接：校验 Key 有效后加密保存 */
    @Transactional(rollbackFor = Exception.class)
    public ZoteroConnectionResponse connectWithApiKey(Long userId, String apiKey) {
        if (!devApiKeyAllowed()) {
            throw new BusinessException(ResultCode.FORBIDDEN, "当前环境未开启 Zotero API Key 连接入口");
        }
        if (apiKey == null || apiKey.isBlank()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请输入 Zotero API Key");
        }
        String trimmedKey = apiKey.trim();
        ZoteroWebApiClient.ZoteroKeyInfo info = webApiClient.fetchCurrentKeyByApiKey(trimmedKey);
        byte[] encrypted = credentialService.encryptApiKey(trimmedKey);
        UserIntegration existing = findByExternalUser(userId, info.userId());
        Long savedId;
        if (existing != null) {
            UserIntegration patch = new UserIntegration();
            patch.setId(existing.getId());
            patch.setExternalUsername(info.username());
            patch.setCredentialType(CREDENTIAL_API_KEY);
            patch.setCredentialEncrypted(encrypted);
            patch.setPermissionScope(info.scopeSummary());
            patch.setStatus(STATUS_ACTIVE);
            integrationMapper.updateById(patch);
            savedId = existing.getId();
            auditService.record(userId, "ZOTERO_REAUTHORIZE", "USER_INTEGRATION", savedId,
                    Map.of("provider", PROVIDER, "credentialType", CREDENTIAL_API_KEY));
        } else {
            UserIntegration entity = new UserIntegration();
            entity.setUserId(userId);
            entity.setProvider(PROVIDER);
            entity.setExternalUserId(info.userId());
            entity.setExternalUsername(info.username());
            entity.setCredentialType(CREDENTIAL_API_KEY);
            entity.setCredentialEncrypted(encrypted);
            entity.setPermissionScope(info.scopeSummary());
            entity.setStatus(STATUS_ACTIVE);
            integrationMapper.insert(entity);
            savedId = entity.getId();
            auditService.record(userId, "ZOTERO_CONNECT", "USER_INTEGRATION", savedId,
                    Map.of("provider", PROVIDER, "credentialType", CREDENTIAL_API_KEY));
        }
        return toResponse(integrationMapper.selectById(savedId));
    }

    /** 断开连接：置 REVOKED 并清空密文；不删除已导入数据 */
    @Transactional(rollbackFor = Exception.class)
    public void revoke(Long userId, Long id) {
        UserIntegration entity = requireOwned(userId, id);
        if (STATUS_REVOKED.equals(entity.getStatus())) {
            return;
        }
        integrationMapper.update(null, new LambdaUpdateWrapper<UserIntegration>()
                .eq(UserIntegration::getId, id)
                .eq(UserIntegration::getUserId, userId)
                .set(UserIntegration::getStatus, STATUS_REVOKED)
                .set(UserIntegration::getCredentialEncrypted, null));
        auditService.record(userId, "ZOTERO_DISCONNECT", "USER_INTEGRATION", id,
                Map.of("provider", PROVIDER));
    }

    /** 是否允许开发期 API Key 入口：开关开启且非 prod 环境 */
    public boolean devApiKeyAllowed() {
        if (!properties.isDevApiKeyEnabled()) {
            return false;
        }
        for (String profile : environment.getActiveProfiles()) {
            if ("prod".equalsIgnoreCase(profile)) {
                return false;
            }
        }
        return true;
    }

    /** 读取并解密连接凭证（仅服务端内部使用，不得写入日志或响应） */
    public Map<String, String> credentialOf(UserIntegration integration) {
        return credentialService.decrypt(integration.getCredentialEncrypted());
    }

    /** 构造 Provider 调用上下文：按凭证类型组装已解密凭证与外部账号标识 */
    public ZoteroConnectionContext contextOf(UserIntegration connection) {
        Map<String, String> credentialMap = credentialOf(connection);
        ZoteroWebApiClient.ZoteroCredential credential;
        if (CREDENTIAL_API_KEY.equals(connection.getCredentialType())) {
            String apiKey = credentialMap.get("apiKey");
            if (apiKey == null || apiKey.isBlank()) {
                throw new BusinessException(ResultCode.ZOTERO_NOT_CONNECTED, "Zotero 连接凭证无效，请重新授权");
            }
            credential = new ZoteroWebApiClient.ZoteroCredential(
                    ZoteroWebApiClient.ZoteroCredential.TYPE_API_KEY, null, null, apiKey);
        } else {
            String token = credentialMap.get("token");
            String secret = credentialMap.get("secret");
            if (token == null || token.isBlank() || secret == null || secret.isBlank()) {
                throw new BusinessException(ResultCode.ZOTERO_NOT_CONNECTED, "Zotero 连接凭证无效，请重新授权");
            }
            credential = new ZoteroWebApiClient.ZoteroCredential(
                    ZoteroWebApiClient.ZoteroCredential.TYPE_OAUTH1, token, secret, null);
        }
        return new ZoteroConnectionContext(credential, connection.getExternalUserId(),
                connection.getExternalUsername());
    }

    /** 凭证失效时标记连接状态为 EXPIRED（状态回写失败不影响主流程） */
    public void markExpired(Long integrationId, String message) {
        if (integrationId == null) {
            return;
        }
        try {
            String summary = message == null ? null
                    : (message.length() > 480 ? message.substring(0, 480) : message);
            integrationMapper.update(null, new LambdaUpdateWrapper<UserIntegration>()
                    .eq(UserIntegration::getId, integrationId)
                    .eq(UserIntegration::getStatus, STATUS_ACTIVE)
                    .set(UserIntegration::getStatus, "EXPIRED")
                    .set(UserIntegration::getLastSyncMessage, summary));
        } catch (RuntimeException ex) {
            // 忽略状态回写异常，避免影响调用方错误返回
        }
    }

    /** 文献库类型校验：仅允许 USER / GROUP */
    public String normalizeLibraryType(String libraryType) {
        if (libraryType == null || libraryType.isBlank()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少文献库类型");
        }
        String upper = libraryType.trim().toUpperCase();
        if (!"USER".equals(upper) && !"GROUP".equals(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的文献库类型：" + libraryType);
        }
        return upper;
    }

    /** 文献库标识校验：格式合法；USER 类型只允许当前连接账号自己的个人库 */
    public String normalizeLibraryId(UserIntegration connection, String libraryType, String libraryId) {
        if (libraryId == null || libraryId.isBlank()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少文献库标识");
        }
        String id = libraryId.trim();
        if (!id.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "文献库标识不合法");
        }
        if ("USER".equals(libraryType) && !id.equals(connection.getExternalUserId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只能访问当前连接账号的个人文献库");
        }
        return id;
    }

    /** 更新连接的最近同步状态（RUNNING / SYNCED / FAILED）与说明；成功时刷新 last_sync_at */
    public void updateSyncState(Long integrationId, String status, String message) {
        LambdaUpdateWrapper<UserIntegration> wrapper = new LambdaUpdateWrapper<UserIntegration>()
                .eq(UserIntegration::getId, integrationId)
                .eq(UserIntegration::getDeleted, 0L)
                .set(UserIntegration::getLastSyncStatus, status)
                .set(UserIntegration::getLastSyncMessage, message);
        if ("SYNCED".equals(status)) {
            wrapper.set(UserIntegration::getLastSyncAt, LocalDateTime.now());
        }
        integrationMapper.update(null, wrapper);
    }

    /** 供导入/同步使用：要求连接存在、属于当前用户且状态 ACTIVE */
    public UserIntegration requireActiveConnection(Long userId, Long integrationId) {
        if (integrationId == null) {
            throw new BusinessException(ResultCode.ZOTERO_NOT_CONNECTED);
        }
        UserIntegration entity = integrationMapper.selectById(integrationId);
        if (entity == null || (entity.getDeleted() != null && entity.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.ZOTERO_NOT_CONNECTED);
        }
        if (!entity.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只能使用本人的 Zotero 连接");
        }
        if (!PROVIDER.equals(entity.getProvider()) || !STATUS_ACTIVE.equals(entity.getStatus())) {
            throw new BusinessException(ResultCode.ZOTERO_NOT_CONNECTED, "Zotero 连接已失效，请重新授权");
        }
        return entity;
    }

    private UserIntegration requireOwned(Long userId, Long id) {
        UserIntegration entity = integrationMapper.selectById(id);
        if (entity == null || (entity.getDeleted() != null && entity.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Zotero 连接不存在");
        }
        if (!entity.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只能操作本人的 Zotero 连接");
        }
        return entity;
    }

    private UserIntegration findByExternalUser(Long userId, String externalUserId) {
        List<UserIntegration> rows = integrationMapper.selectList(
                new LambdaQueryWrapper<UserIntegration>()
                        .eq(UserIntegration::getUserId, userId)
                        .eq(UserIntegration::getProvider, PROVIDER)
                        .eq(UserIntegration::getExternalUserId, externalUserId)
                        .eq(UserIntegration::getDeleted, 0L)
                        .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private ZoteroConnectionResponse toResponse(UserIntegration entity) {
        return new ZoteroConnectionResponse(entity.getId(), entity.getProvider(),
                entity.getExternalUserId(), entity.getExternalUsername(), entity.getCredentialType(),
                entity.getPermissionScope(), entity.getStatus(), entity.getLastSyncAt(),
                entity.getLastSyncStatus(), entity.getLastSyncMessage(), entity.getCreatedAt());
    }
}
