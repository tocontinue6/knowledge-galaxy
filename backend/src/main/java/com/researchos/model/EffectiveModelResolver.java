package com.researchos.model;

import com.researchos.common.exception.BusinessException;
import com.researchos.conversation.Conversation;
import com.researchos.conversation.mapper.ConversationMapper;
import com.researchos.project.Project;
import com.researchos.project.mapper.ProjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 统一模型解析：所有 Agent 入口（对话、选区提问、总结、翻译、收集链接、知识抽取）
 * 都经由本类取模型，避免各 Service 各自读取平台配置导致"某些入口仍用默认模型"。
 *
 * 解析优先级：显式 override > 会话锁定 > 项目默认 > 账号默认 > 平台默认。
 * 会话锁定与项目默认尚未建模，参数先保留，当前落到账号默认与平台默认。
 */
@Component
public class EffectiveModelResolver {

    private static final Logger log = LoggerFactory.getLogger(EffectiveModelResolver.class);
    private static final String PLATFORM = "PLATFORM";
    private static final String BYOK = "BYOK";
    private static final String OFFLINE_LABEL = "mock(离线)";

    private final ModelProfileService profileService;
    private final ModelClientFactory clientFactory;
    private final ModelClient platformClient;
    private final ModelProperties platformProperties;
    private final AiPreferenceService aiPreferenceService;
    private final ConversationMapper conversationMapper;
    private final ProjectMapper projectMapper;
    private final PlatformModelAccessService platformAccessService;

    public EffectiveModelResolver(ModelProfileService profileService,
                                  ModelClientFactory clientFactory,
                                  ModelClient platformClient,
                                  ModelProperties platformProperties,
                                  AiPreferenceService aiPreferenceService,
                                  ConversationMapper conversationMapper,
                                  ProjectMapper projectMapper,
                                  PlatformModelAccessService platformAccessService) {
        this.profileService = profileService;
        this.clientFactory = clientFactory;
        this.platformClient = platformClient;
        this.platformProperties = platformProperties;
        this.aiPreferenceService = aiPreferenceService;
        this.conversationMapper = conversationMapper;
        this.projectMapper = projectMapper;
        this.platformAccessService = platformAccessService;
    }

    /**
     * 入口解析：显式选择 > 会话锁定 > 项目默认 > 账号默认 > 平台默认。
     * 锁定/项目默认档案被删除或停用时静默回落下一级，避免历史配置阻塞对话。
     *
     * @param conversationId 会话编号，用于读取会话锁定模型
     * @param projectId      项目编号，用于读取项目默认模型
     */
    public ResolvedModel resolve(Long userId, Long conversationId, Long projectId,
                                 Long overrideProfileId) {
        boolean demoMode = aiPreferenceService.demoMode(userId);
        if (overrideProfileId != null) {
            ModelProfile profile = profileService.requireUsable(userId, overrideProfileId);
            return demoMode ? offline(profile.getId()) : fromProfile(profile);
        }
        ModelProfile locked = usableOrNull(userId, conversationModel(conversationId));
        if (locked != null) {
            return demoMode ? offline(locked.getId()) : fromProfile(locked);
        }
        ModelProfile projectDefault = usableOrNull(userId, projectModel(projectId));
        if (projectDefault != null) {
            return demoMode ? offline(projectDefault.getId()) : fromProfile(projectDefault);
        }
        ModelProfile accountDefault = profileService.accountDefault(userId);
        if (demoMode) {
            // 演示模式保留所选档案编号便于追踪，但客户端强制离线
            return offline(accountDefault == null ? null : accountDefault.getId());
        }
        if (accountDefault != null) {
            return fromProfile(accountDefault);
        }
        return platformFor(userId);
    }

    /** 只取档案编号：null 表示平台默认，便于写入运行与任务快照。 */
    public Long resolveProfileId(Long userId, Long conversationId, Long projectId,
                                 Long overrideProfileId) {
        return resolve(userId, conversationId, projectId, overrideProfileId).profileId();
    }

    /**
     * 响应展示用：按「锁定 > 项目默认 > 账号默认」计算有效档案编号，null 表示平台默认。
     * 不做演示模式离线处理，只用于前端同步输入区选择。
     */
    public Long resolveEffectiveProfileId(Long userId, Long lockedProfileId, Long projectId) {
        ModelProfile locked = usableOrNull(userId, lockedProfileId);
        if (locked != null) {
            return locked.getId();
        }
        ModelProfile projectDefault = usableOrNull(userId, projectModel(projectId));
        if (projectDefault != null) {
            return projectDefault.getId();
        }
        ModelProfile accountDefault = profileService.accountDefault(userId);
        return accountDefault == null ? null : accountDefault.getId();
    }

    /** 读取会话锁定模型；会话不存在或已删除时返回 null */
    private Long conversationModel(Long conversationId) {
        if (conversationId == null) {
            return null;
        }
        Conversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null
                || (conversation.getDeleted() != null && conversation.getDeleted() != 0L)) {
            return null;
        }
        return conversation.getModelProfileId();
    }

    /** 读取项目默认模型；项目不存在或已删除时返回 null */
    private Long projectModel(Long projectId) {
        if (projectId == null) {
            return null;
        }
        Project project = projectMapper.selectById(projectId);
        if (project == null || (project.getDeleted() != null && project.getDeleted() != 0L)) {
            return null;
        }
        return project.getModelProfileId();
    }

    /** 锁定/项目默认档案不可用时静默回落，避免历史配置阻塞对话 */
    private ModelProfile usableOrNull(Long userId, Long profileId) {
        if (profileId == null) {
            return null;
        }
        try {
            return profileService.requireUsable(userId, profileId);
        } catch (BusinessException ex) {
            log.warn("模型偏好不可用，已回落下一级 userId={} profileId={} cause={}",
                    userId, profileId, ex.getMessage());
            return null;
        }
    }

    /**
     * 运行与任务重试：严格按创建时快照执行，null 表示平台默认，
     * 不再解析账号默认，避免默认变更影响进行中的任务。
     */
    public ResolvedModel resolveSnapshot(Long userId, Long modelProfileId) {
        if (aiPreferenceService.demoMode(userId)) {
            return offline(modelProfileId);
        }
        if (modelProfileId == null) {
            return platformFor(userId);
        }
        return fromProfile(profileService.requireUsable(userId, modelProfileId));
    }

    /** 当前用户是否允许使用平台默认模型（白名单演示账号） */
    public boolean canUsePlatformModel(Long userId) {
        return platformAccessService.isAllowed(userId);
    }

    /** 平台默认模型：供主模型失败时自动回退使用，仅白名单账号可用。 */
    public ResolvedModel platformDefault(Long userId) {
        return platformFor(userId);
    }

    /** 平台默认模型标识：无 Key 或 provider=mock 时显式标注离线，避免误认为真实调用。 */
    public String platformModelName() {
        String provider = platformProperties.getProvider() == null
                ? "mock" : platformProperties.getProvider().trim();
        boolean hasKey = platformProperties.getApiKey() != null
                && !platformProperties.getApiKey().isBlank();
        return !"mock".equalsIgnoreCase(provider) && hasKey
                ? platformProperties.getChatModel() : OFFLINE_LABEL;
    }

    private ResolvedModel fromProfile(ModelProfile profile) {
        String billSource = profile.getUserId() != null && profile.getUserId() == 0L
                ? PLATFORM : BYOK;
        return new ResolvedModel(profile.getId(), profile.getModelName(), profile.getProvider(),
                clientFactory.create(profile), billSource,
                profile.getInputPriceMicros() == null ? 0L : profile.getInputPriceMicros(),
                profile.getOutputPriceMicros() == null ? 0L : profile.getOutputPriceMicros(), false);
    }

    private ResolvedModel platformFor(Long userId) {
        platformAccessService.requireAllowed(userId);
        return new ResolvedModel(null, platformModelName(), platformProperties.getProvider(),
                platformClient, PLATFORM,
                platformProperties.getInputPriceMicros(), platformProperties.getOutputPriceMicros(),
                false);
    }

    /** 演示模式：强制离线客户端，计费来源记 PLATFORM 但标记 offline，不扣平台额度。 */
    private ResolvedModel offline(Long profileId) {
        return new ResolvedModel(profileId, OFFLINE_LABEL, "mock",
                clientFactory.create(null), PLATFORM, 0L, 0L, true);
    }

    /** 解析结果：客户端、模型标识与计费来源，供各入口统一使用。 */
    public record ResolvedModel(Long profileId, String modelName, String provider,
                                ModelClient client, String billSource,
                                long inputPriceMicros, long outputPriceMicros,
                                boolean offline) {
    }
}
