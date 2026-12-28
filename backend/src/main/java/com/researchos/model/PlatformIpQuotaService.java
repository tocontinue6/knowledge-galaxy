package com.researchos.model;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.ClientIpContext;
import com.researchos.model.mapper.PlatformIpUsageMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 平台 API Key 按客户端 IP 的每日额度限制（默认每 IP 每日 1 元）。
 * 仅对真实使用服务端平台密钥的调用计数；BYOK 模型不计入。
 * 金额按平台模型目录价格（未命中时回落环境变量价格）与字符估算 token 折算，单位微元。
 */
@Service
public class PlatformIpQuotaService {

    private static final Logger log = LoggerFactory.getLogger(PlatformIpQuotaService.class);
    private static final String UNKNOWN_IP = "unknown";
    private static final int DEFAULT_MULTIPLIER_BP = 10_000;

    private final PlatformIpUsageMapper mapper;
    private final ModelProperties properties;
    private final ModelCatalogService catalogService;

    public PlatformIpQuotaService(PlatformIpUsageMapper mapper, ModelProperties properties,
                                  ModelCatalogService catalogService) {
        this.mapper = mapper;
        this.properties = properties;
        this.catalogService = catalogService;
    }

    /** 调用前校验：当前 IP 当日累计消费达到上限时拒绝；mock/无 Key 不限制 */
    public void requireWithinQuota(String kind) {
        if (!activeFor(kind)) {
            return;
        }
        long limit = properties.getPlatformIpDailyLimitMicros();
        if (limit <= 0) {
            return;
        }
        String ip = currentIp();
        PlatformIpUsage usage = find(LocalDate.now(), ip);
        long used = usage == null || usage.getCostMicros() == null ? 0L : usage.getCostMicros();
        if (used >= limit) {
            String yuan = formatYuan(limit);
            throw new BusinessException(ResultCode.QUOTA_EXCEEDED,
                    "当前 IP 今日平台 API 额度（" + yuan + " 元）已用尽，请明日再试或配置你自己的模型 API Key");
        }
    }

    /** 调用成功后累计消费：LLM 按输入/输出字符折算 token，Embedding 按输入字符折算 */
    public void recordLlmCost(String modelName, int promptChars, int completionChars) {
        if (!activeFor("LLM")) {
            return;
        }
        int promptTokens = estimateTokens(promptChars);
        int completionTokens = estimateTokens(completionChars);
        Optional<ModelCatalogService.PlatformPricing> pricing = catalogService.platformPricing(modelName);
        long inputMicros = properties.getInputPriceMicros();
        long outputMicros = properties.getOutputPriceMicros();
        int multiplierBp = DEFAULT_MULTIPLIER_BP;
        boolean free = false;
        if (pricing.isPresent()) {
            ModelCatalogService.PlatformPricing item = pricing.get();
            inputMicros = item.inputPriceMicros();
            outputMicros = item.outputPriceMicros();
            multiplierBp = item.multiplierBp();
            free = item.free();
        }
        long cost = free ? 0L
                : (promptTokens * inputMicros + completionTokens * outputMicros)
                        * multiplierBp / 10_000_000L;
        addCost(cost, 1);
    }

    public void recordEmbeddingCost(String modelName, int inputChars) {
        if (!activeFor("EMBEDDING")) {
            return;
        }
        int tokens = estimateTokens(inputChars);
        Optional<ModelCatalogService.PlatformPricing> pricing = catalogService.platformPricing(modelName);
        long inputMicros = properties.getEmbeddingInputPriceMicros();
        int multiplierBp = DEFAULT_MULTIPLIER_BP;
        boolean free = false;
        if (pricing.isPresent()) {
            ModelCatalogService.PlatformPricing item = pricing.get();
            inputMicros = item.inputPriceMicros();
            multiplierBp = item.multiplierBp();
            free = item.free();
        }
        long cost = free ? 0L : (tokens * inputMicros) * multiplierBp / 10_000_000L;
        addCost(cost, 1);
    }

    /** 当前 IP 当日已用消费（微元），供自检与排查 */
    public long dailyCostMicros(String clientIp) {
        PlatformIpUsage usage = find(LocalDate.now(), normalizeIp(clientIp));
        return usage == null || usage.getCostMicros() == null ? 0L : usage.getCostMicros();
    }

    public String currentIp() {
        return normalizeIp(ClientIpContext.current());
    }

    private boolean activeFor(String kind) {
        String provider = properties.getProvider() == null ? "mock" : properties.getProvider().trim();
        boolean hasKey = properties.getApiKey() != null && !properties.getApiKey().isBlank();
        if ("mock".equalsIgnoreCase(provider) || !hasKey) {
            return false;
        }
        // Embedding 仅 bailian 供应商会使用平台 Key，其余供应商使用离线向量不计费
        if ("EMBEDDING".equalsIgnoreCase(kind)) {
            return "bailian".equalsIgnoreCase(provider);
        }
        return true;
    }

    private void addCost(long costMicros, int calls) {
        if (costMicros <= 0) {
            // 即使本次估算为 0，也记录调用次数，便于排查是否走了平台 Key
            costMicros = 0;
        }
        LocalDate today = LocalDate.now();
        String ip = currentIp();
        PlatformIpUsage existing = find(today, ip);
        if (existing == null) {
            PlatformIpUsage row = new PlatformIpUsage();
            row.setUsageDate(today);
            row.setClientIp(ip);
            row.setCostMicros(costMicros);
            row.setCallCount(calls);
            row.setDeleted(0L);
            try {
                mapper.insert(row);
                return;
            } catch (DuplicateKeyException ex) {
                // 并发首次插入：唯一键兜底后改为更新
            }
        }
        int updated = mapper.update(null, new LambdaUpdateWrapper<PlatformIpUsage>()
                .eq(PlatformIpUsage::getUsageDate, today)
                .eq(PlatformIpUsage::getClientIp, ip)
                .eq(PlatformIpUsage::getDeleted, 0L)
                .setSql("cost_micros = cost_micros + " + costMicros)
                .setSql("call_count = call_count + " + calls)
                .set(PlatformIpUsage::getUpdatedAt, LocalDateTime.now()));
        if (updated == 0) {
            log.warn("平台 IP 消费统计更新失败 ip={} costMicros={}", ip, costMicros);
        }
    }

    private PlatformIpUsage find(LocalDate date, String ip) {
        return mapper.selectOne(new LambdaQueryWrapper<PlatformIpUsage>()
                .eq(PlatformIpUsage::getUsageDate, date)
                .eq(PlatformIpUsage::getClientIp, ip)
                .eq(PlatformIpUsage::getDeleted, 0L)
                .last("LIMIT 1"));
    }

    private static String normalizeIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return UNKNOWN_IP;
        }
        String trimmed = ip.trim();
        return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
    }

    private static int estimateTokens(int chars) {
        if (chars <= 0) {
            return 0;
        }
        return (int) Math.ceil(chars / 1.6);
    }

    private static String formatYuan(long micros) {
        if (micros % 1_000_000L == 0) {
            return String.valueOf(micros / 1_000_000L);
        }
        return String.format("%.2f", micros / 1_000_000.0);
    }
}
