package com.researchos.quota;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.agent.usage.RunUsageService;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.quota.dto.AdminQuotaItem;
import com.researchos.quota.dto.AdminQuotaUpdateRequest;
import com.researchos.quota.dto.PlanResponse;
import com.researchos.quota.dto.PlanUpsertRequest;
import com.researchos.quota.dto.QuotaSummaryResponse;
import com.researchos.quota.dto.QuotaUsageItem;
import com.researchos.quota.mapper.AiPlanMapper;
import com.researchos.quota.mapper.AiQuotaMapper;
import com.researchos.config.ConfigService;
import com.researchos.quota.mapper.AiUsageMapper;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * AI 套餐与额度用例：当月额度自动开通、套餐切换、管理员调整与用量查询、公共消耗入口。
 * 额度按自然月一行（user_id + period_start），所有查询显式带 deleted = 0。
 */
@Service
public class QuotaService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_RECENT_USAGE = 10;
    private static final int DEFAULT_MONTHLY_QUOTA = 200;
    private static final int MAX_BUSINESS_TYPE_LENGTH = 32;
    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String DEFAULT_PLAN_CODE = "FREE";

    private final AiPlanMapper planMapper;
    private final AiQuotaMapper quotaMapper;
    private final AiUsageMapper usageMapper;
    private final SysUserMapper userMapper;
    private final AuditService auditService;
    private final RunUsageService runUsageService;
    private final ConfigService configService;

    public QuotaService(AiPlanMapper planMapper, AiQuotaMapper quotaMapper, AiUsageMapper usageMapper,
                        SysUserMapper userMapper, AuditService auditService,
                        RunUsageService runUsageService, ConfigService configService) {
        this.planMapper = planMapper;
        this.quotaMapper = quotaMapper;
        this.usageMapper = usageMapper;
        this.userMapper = userMapper;
        this.auditService = auditService;
        this.runUsageService = runUsageService;
        this.configService = configService;
    }

    // ------------------------------------------------------------------ 用户端

    public QuotaSummaryResponse myQuota(Long userId) {
        AiQuota quota = ensureCurrentQuota(userId);
        return buildSummary(quota);
    }

    /** 可订阅的套餐（启用中），供普通用户切换套餐时选择 */
    public List<PlanResponse> activePlans() {
        return planMapper.selectList(new LambdaQueryWrapper<AiPlan>()
                        .eq(AiPlan::getDeleted, 0L)
                        .eq(AiPlan::getActive, 1)
                        .orderByAsc(AiPlan::getSortNo)
                        .orderByAsc(AiPlan::getId))
                .stream().map(this::toPlanResponse).toList();
    }

    /** 支付成功后开通套餐：只更新当月额度，调用方必须是 PaymentService */
    @Transactional(rollbackFor = Exception.class)
    public QuotaSummaryResponse subscribe(Long userId, Long planId) {
        AiPlan plan = requirePlan(planId);
        if (plan.getActive() == null || plan.getActive() != 1) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该套餐已下架，暂时无法订阅");
        }
        AiQuota quota = ensureCurrentQuota(userId);
        AiQuota patch = new AiQuota();
        patch.setId(quota.getId());
        patch.setPlanId(plan.getId());
        patch.setMonthlyQuota(plan.getMonthlyQuota() == null ? DEFAULT_MONTHLY_QUOTA : plan.getMonthlyQuota());
        patch.setStatus(STATUS_ACTIVE);
        quotaMapper.updateById(patch);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("planId", plan.getId());
        detail.put("planCode", plan.getCode());
        detail.put("monthlyQuota", patch.getMonthlyQuota());
        auditService.record(userId, "AI_PLAN_SUBSCRIBE", "AI_PLAN", plan.getId(), detail);
        return buildSummary(quotaMapper.selectById(quota.getId()));
    }

    // ------------------------------------------------------------------ 公共消耗入口

    /**
     * 扣除当月 AI 额度并写用量流水。额度不足抛 42212「AI 额度不足」，由调用方决定是否补偿。
     */
    @Transactional(rollbackFor = Exception.class)
    public void consume(Long userId, String businessType, int amount, String note) {
        if (userId == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少用户标识");
        }
        if (amount <= 0) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "消耗额度必须大于 0");
        }
        String normalizedType = businessType == null ? "" : businessType.trim();
        if (normalizedType.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少业务类型");
        }
        if (normalizedType.length() > MAX_BUSINESS_TYPE_LENGTH) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "业务类型不能超过 32 字");
        }

        AiQuota quota = ensureCurrentQuota(userId);
        // 条件更新保证并发下不会把已用额度刷到超过总额度
        int updated = quotaMapper.update(null, new LambdaUpdateWrapper<AiQuota>()
                .eq(AiQuota::getId, quota.getId())
                .eq(AiQuota::getDeleted, 0L)
                .apply("used_quota + {0} <= monthly_quota", amount)
                .setSql("used_quota = used_quota + " + amount));
        if (updated == 0) {
            throw new BusinessException(ResultCode.QUOTA_EXCEEDED, "AI 额度不足");
        }

        AiUsage usage = new AiUsage();
        usage.setUserId(userId);
        usage.setBusinessType(normalizedType);
        usage.setAmount(amount);
        usage.setNote(trimNote(note));
        usageMapper.insert(usage);

        Map<String, Object> detail = new HashMap<>();
        detail.put("businessType", normalizedType);
        detail.put("amount", amount);
        auditService.record(userId, "AI_QUOTA_CONSUME", "AI_USAGE", usage.getId(), detail);
    }

    // ------------------------------------------------------------------ 管理端

    public PageResult<AdminQuotaItem> adminList(String keyword, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getDeleted, 0L);
        if (keyword != null && !keyword.isBlank()) {
            String trimmed = keyword.trim();
            wrapper.and(w -> w.like(SysUser::getEmail, trimmed)
                    .or().like(SysUser::getDisplayName, trimmed));
        }
        wrapper.orderByDesc(SysUser::getId);
        Page<SysUser> page = userMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        List<SysUser> users = page.getRecords();
        if (users.isEmpty()) {
            return new PageResult<>(List.of(), 0L, safePageNum, safePageSize);
        }

        List<Long> userIds = users.stream().map(SysUser::getId).toList();
        Map<Long, AiQuota> quotas = quotaMapper.selectList(new LambdaQueryWrapper<AiQuota>()
                        .in(AiQuota::getUserId, userIds)
                        .eq(AiQuota::getPeriodStart, currentPeriodStart())
                        .eq(AiQuota::getDeleted, 0L))
                .stream()
                .collect(Collectors.toMap(AiQuota::getUserId, Function.identity(), (first, second) -> first));
        Map<Long, AiPlan> plans = loadPlans(quotas.values().stream()
                .map(AiQuota::getPlanId)
                .filter(Objects::nonNull)
                .distinct()
                .toList());

        List<AdminQuotaItem> records = users.stream()
                .map(user -> toAdminItem(user, quotas.get(user.getId()), plans))
                .toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public AdminQuotaItem adjust(Long actorId, Long userId, AdminQuotaUpdateRequest request) {
        SysUser user = requireUser(userId);
        AiPlan plan = request.planId() == null ? null : requirePlan(request.planId());
        AiQuota quota = ensureCurrentQuota(userId);

        int monthlyQuota = request.monthlyQuota() != null
                ? request.monthlyQuota()
                : plan != null && plan.getMonthlyQuota() != null
                        ? plan.getMonthlyQuota()
                        : quota.getMonthlyQuota();

        AiQuota patch = new AiQuota();
        patch.setId(quota.getId());
        if (plan != null) {
            patch.setPlanId(plan.getId());
        }
        patch.setMonthlyQuota(monthlyQuota);
        patch.setStatus(STATUS_ACTIVE);
        quotaMapper.updateById(patch);

        AiQuota refreshed = quotaMapper.selectById(quota.getId());
        Map<String, Object> detail = new HashMap<>();
        detail.put("planId", refreshed.getPlanId());
        detail.put("monthlyQuota", refreshed.getMonthlyQuota());
        detail.put("usedQuota", refreshed.getUsedQuota());
        auditService.record(actorId, "AI_QUOTA_ADJUST", "USER", userId, detail);
        List<Long> planIds = refreshed.getPlanId() == null ? List.of() : List.of(refreshed.getPlanId());
        return toAdminItem(user, refreshed, loadPlans(planIds));
    }

    public PageResult<QuotaUsageItem> adminUsage(Long userId, int pageNum, int pageSize) {
        requireUser(userId);
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<AiUsage> page = usageMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<AiUsage>()
                        .eq(AiUsage::getUserId, userId)
                        .eq(AiUsage::getDeleted, 0L)
                        .orderByDesc(AiUsage::getId));
        List<QuotaUsageItem> records = page.getRecords().stream().map(this::toUsageItem).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    public List<PlanResponse> adminPlans() {
        return planMapper.selectList(new LambdaQueryWrapper<AiPlan>()
                        .eq(AiPlan::getDeleted, 0L)
                        .orderByAsc(AiPlan::getSortNo)
                        .orderByAsc(AiPlan::getId))
                .stream().map(this::toPlanResponse).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public PlanResponse createPlan(Long actorId, PlanUpsertRequest request) {
        String code = normalizeCode(request.code());
        requireCodeAvailable(code, null);

        AiPlan plan = new AiPlan();
        plan.setCode(code);
        applyPlan(plan, request);
        planMapper.insert(plan);

        Map<String, Object> detail = new HashMap<>();
        detail.put("code", code);
        detail.put("monthlyQuota", plan.getMonthlyQuota());
        auditService.record(actorId, "AI_PLAN_CREATE", "AI_PLAN", plan.getId(), detail);
        return toPlanResponse(planMapper.selectById(plan.getId()));
    }

    @Transactional(rollbackFor = Exception.class)
    public PlanResponse updatePlan(Long actorId, Long planId, PlanUpsertRequest request) {
        AiPlan existing = requirePlan(planId);
        String code = normalizeCode(request.code());
        requireCodeAvailable(code, existing.getId());

        AiPlan patch = new AiPlan();
        patch.setId(existing.getId());
        patch.setCode(code);
        applyPlan(patch, request);
        planMapper.updateById(patch);

        Map<String, Object> detail = new HashMap<>();
        detail.put("code", code);
        detail.put("monthlyQuota", patch.getMonthlyQuota());
        auditService.record(actorId, "AI_PLAN_UPDATE", "AI_PLAN", existing.getId(), detail);
        return toPlanResponse(planMapper.selectById(existing.getId()));
    }

    /** 软删套餐：历史额度行保留 planId，仅不再出现在可选列表 */
    @Transactional(rollbackFor = Exception.class)
    public void deletePlan(Long actorId, Long planId) {
        AiPlan existing = requirePlan(planId);
        AiPlan patch = new AiPlan();
        patch.setId(existing.getId());
        patch.setDeleted(existing.getId());
        planMapper.updateById(patch);
        auditService.record(actorId, "AI_PLAN_DELETE", "AI_PLAN", existing.getId(),
                Map.of("code", existing.getCode()));
    }

    // ------------------------------------------------------------------ 内部

    /** 当月额度不存在时按 FREE 套餐自动开通（并发同用户时以先落库者为准） */
    private AiQuota ensureCurrentQuota(Long userId) {
        LocalDate periodStart = currentPeriodStart();
        AiQuota existing = findCurrentQuota(userId, periodStart);
        if (existing != null) {
            return existing;
        }
        AiPlan freePlan = findPlanByCode(DEFAULT_PLAN_CODE);
        AiQuota quota = new AiQuota();
        quota.setUserId(userId);
        quota.setPlanId(freePlan == null ? null : freePlan.getId());
        quota.setMonthlyQuota(freePlan == null || freePlan.getMonthlyQuota() == null
                ? DEFAULT_MONTHLY_QUOTA : freePlan.getMonthlyQuota());
        quota.setUsedQuota(0);
        quota.setPeriodStart(periodStart);
        quota.setPeriodEnd(periodStart.plusMonths(1).minusDays(1));
        quota.setStatus(STATUS_ACTIVE);
        try {
            quotaMapper.insert(quota);
        } catch (DuplicateKeyException ex) {
            return findCurrentQuota(userId, periodStart);
        }
        return quotaMapper.selectById(quota.getId());
    }

    private AiQuota findCurrentQuota(Long userId, LocalDate periodStart) {
        List<AiQuota> rows = quotaMapper.selectList(new LambdaQueryWrapper<AiQuota>()
                .eq(AiQuota::getUserId, userId)
                .eq(AiQuota::getPeriodStart, periodStart)
                .eq(AiQuota::getDeleted, 0L)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private AiPlan findPlanByCode(String code) {
        List<AiPlan> rows = planMapper.selectList(new LambdaQueryWrapper<AiPlan>()
                .eq(AiPlan::getCode, code)
                .eq(AiPlan::getDeleted, 0L)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private AiPlan requirePlan(Long planId) {
        if (planId == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少套餐标识");
        }
        AiPlan plan = planMapper.selectById(planId);
        if (plan == null || (plan.getDeleted() != null && plan.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "套餐不存在或已删除");
        }
        return plan;
    }

    private SysUser requireUser(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null || (user.getDeleted() != null && user.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "用户不存在或已注销");
        }
        return user;
    }

    private void requireCodeAvailable(String code, Long excludeId) {
        LambdaQueryWrapper<AiPlan> wrapper = new LambdaQueryWrapper<AiPlan>()
                .eq(AiPlan::getCode, code)
                .eq(AiPlan::getDeleted, 0L)
                .ne(excludeId != null, AiPlan::getId, excludeId);
        if (planMapper.selectCount(wrapper) > 0) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "套餐编码已存在");
        }
    }

    private void applyPlan(AiPlan plan, PlanUpsertRequest request) {
        plan.setName(request.name().trim());
        plan.setDescription(request.description());
        plan.setMonthlyQuota(request.monthlyQuota());
        plan.setPrice(request.price() == null ? BigDecimal.ZERO : request.price());
        plan.setActive(request.active() == null || request.active() != 0 ? 1 : 0);
        plan.setSortNo(request.sortNo() == null ? 0 : request.sortNo());
    }

    private Map<Long, AiPlan> loadPlans(List<Long> planIds) {
        if (planIds.isEmpty()) {
            return Map.of();
        }
        return planMapper.selectList(new LambdaQueryWrapper<AiPlan>()
                        .in(AiPlan::getId, planIds)
                        .eq(AiPlan::getDeleted, 0L))
                .stream()
                .collect(Collectors.toMap(AiPlan::getId, Function.identity(), (first, second) -> first));
    }

    private QuotaSummaryResponse buildSummary(AiQuota quota) {
        AiPlan plan = quota.getPlanId() == null ? null : planMapper.selectById(quota.getPlanId());
        List<QuotaUsageItem> recent = usageMapper.selectList(new LambdaQueryWrapper<AiUsage>()
                        .eq(AiUsage::getUserId, quota.getUserId())
                        .eq(AiUsage::getDeleted, 0L)
                        .orderByDesc(AiUsage::getId)
                        .last("LIMIT " + MAX_RECENT_USAGE))
                .stream().map(this::toUsageItem).toList();
        int monthlyQuota = quota.getMonthlyQuota() == null ? 0 : quota.getMonthlyQuota();
        int usedQuota = quota.getUsedQuota() == null ? 0 : quota.getUsedQuota();
        // 免费 token 池只做提示，不改变按次额度与调用链路
        int freeTokens = configService.freeTokensMonthly();
        LocalDate periodStart = quota.getPeriodStart() == null ? currentPeriodStart() : quota.getPeriodStart();
        LocalDate periodEnd = quota.getPeriodEnd() == null
                ? periodStart.plusMonths(1).minusDays(1) : quota.getPeriodEnd();
        long usedPlatformTokens = runUsageService.totalPlatformTokens(
                quota.getUserId(), periodStart, periodEnd);
        boolean freeTokensExhausted = freeTokens > 0 && usedPlatformTokens >= freeTokens;
        return new QuotaSummaryResponse(quota.getPlanId(),
                plan == null ? null : plan.getCode(),
                plan == null ? null : plan.getName(),
                monthlyQuota, usedQuota, Math.max(monthlyQuota - usedQuota, 0),
                quota.getPeriodStart(), quota.getPeriodEnd(), recent,
                freeTokens, usedPlatformTokens, freeTokensExhausted);
    }

    private AdminQuotaItem toAdminItem(SysUser user, AiQuota quota, Map<Long, AiPlan> plans) {
        if (quota == null) {
            return new AdminQuotaItem(user.getId(), user.getEmail(), user.getDisplayName(),
                    null, null, null, 0, 0, 0, null, null, null);
        }
        AiPlan plan = quota.getPlanId() == null ? null : plans.get(quota.getPlanId());
        int monthlyQuota = quota.getMonthlyQuota() == null ? 0 : quota.getMonthlyQuota();
        int usedQuota = quota.getUsedQuota() == null ? 0 : quota.getUsedQuota();
        return new AdminQuotaItem(user.getId(), user.getEmail(), user.getDisplayName(),
                quota.getPlanId(),
                plan == null ? null : plan.getCode(),
                plan == null ? null : plan.getName(),
                monthlyQuota, usedQuota, Math.max(monthlyQuota - usedQuota, 0),
                quota.getPeriodStart(), quota.getPeriodEnd(), quota.getStatus());
    }

    private PlanResponse toPlanResponse(AiPlan plan) {
        return new PlanResponse(plan.getId(), plan.getCode(), plan.getName(), plan.getDescription(),
                plan.getMonthlyQuota(), plan.getPrice(),
                plan.getActive() != null && plan.getActive() == 1, plan.getSortNo());
    }

    private QuotaUsageItem toUsageItem(AiUsage usage) {
        return new QuotaUsageItem(usage.getId(), usage.getBusinessType(), usage.getAmount(),
                usage.getModelName(), usage.getNote(), usage.getCreatedAt());
    }

    private String normalizeCode(String code) {
        return code == null ? "" : code.trim().toUpperCase();
    }

    private String trimNote(String note) {
        if (note == null) {
            return null;
        }
        String trimmed = note.trim();
        return trimmed.length() > 500 ? trimmed.substring(0, 500) : trimmed;
    }

    private LocalDate currentPeriodStart() {
        return LocalDate.now().withDayOfMonth(1);
    }
}
