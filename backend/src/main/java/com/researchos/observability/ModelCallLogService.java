package com.researchos.observability;

import com.researchos.common.util.TraceIdHolder;
import com.researchos.observability.dto.ModelCallDailyRow;
import com.researchos.observability.dto.ModelCallDailyStat;
import com.researchos.observability.dto.ModelCallErrorRow;
import com.researchos.observability.dto.ModelCallErrorStat;
import com.researchos.observability.dto.ModelCallModelRow;
import com.researchos.observability.dto.ModelCallOverviewResponse;
import com.researchos.observability.dto.ModelCallStat;
import com.researchos.observability.dto.ModelCallTotalRow;
import com.researchos.observability.dto.ModelStatusItem;
import com.researchos.observability.dto.ModelStatusRow;
import com.researchos.observability.mapper.ModelCallLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 模型调用日志与看板：写入失败只告警，绝不影响业务调用；
 * 统计在数据库侧聚合，P95 取当前时间范围内升序延迟列表的 95% 分位。
 */
@Service
public class ModelCallLogService {

    private static final Logger log = LoggerFactory.getLogger(ModelCallLogService.class);
    private static final double CHARS_PER_TOKEN = 1.6;
    private static final int SAMPLE_THRESHOLD = 5;

    private final ModelCallLogMapper mapper;

    public ModelCallLogService(ModelCallLogMapper mapper) {
        this.mapper = mapper;
    }

    /** 写入一次模型调用日志；异常吞掉，保证可观测性不影响主流程 */
    public void record(CallSnapshot snapshot) {
        try {
            ModelCallLog row = new ModelCallLog();
            row.setRequestId(TraceIdHolder.get());
            row.setUserId(snapshot.userId());
            row.setRunId(snapshot.runId());
            row.setTaskId(snapshot.taskId());
            row.setModelProfileId(snapshot.modelProfileId());
            row.setProvider(snapshot.provider());
            row.setModelName(snapshot.modelName());
            row.setAction(snapshot.action() == null ? "UNKNOWN" : snapshot.action());
            row.setLatencyMs(snapshot.latencyMs());
            row.setStatus(snapshot.success() ? "SUCCESS" : "FAILED");
            row.setRetryCount(snapshot.retryCount());
            row.setPromptTokens(estimateTokens(snapshot.promptChars()));
            row.setCompletionTokens(estimateTokens(snapshot.completionChars()));
            row.setErrorCode(snapshot.errorCode());
            row.setInputChars(snapshot.inputChars());
            row.setInputHash(snapshot.inputHash());
            mapper.insert(row);
        } catch (RuntimeException ex) {
            log.warn("模型调用日志写入失败 provider={} model={} cause={}",
                    snapshot.provider(), snapshot.modelName(), ex.getMessage());
        }
    }

    public ModelCallOverviewResponse overview(LocalDate from, LocalDate to) {
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime end = to.plusDays(1).atStartOfDay();
        ModelCallTotalRow total = mapper.total(start, end);
        long totalCalls = total == null ? 0 : nvl(total.getTotal());
        long successCalls = total == null ? 0 : nvl(total.getSuccessCalls());
        int avgLatency = total == null ? 0 : (int) nvl(total.getAvgLatencyMs());
        int p95 = p95(mapper.latencies(start, end));

        List<ModelCallStat> byModel = mapper.byModel(start, end).stream()
                .map(row -> new ModelCallStat(row.getModelName(), row.getProvider(),
                        nvl(row.getCalls()), nvl(row.getSuccessCalls()),
                        rate(nvl(row.getSuccessCalls()), nvl(row.getCalls())),
                        (int) nvl(row.getAvgLatencyMs()),
                        nvl(row.getPromptTokens()), nvl(row.getCompletionTokens())))
                .toList();
        List<ModelCallErrorStat> errors = mapper.topErrors(start, end).stream()
                .map(row -> new ModelCallErrorStat(row.getErrorCode(), nvl(row.getCalls())))
                .toList();
        List<ModelCallDailyStat> daily = mapper.daily(start, end).stream()
                .map(row -> new ModelCallDailyStat(row.getStatDate(), nvl(row.getCalls()),
                        nvl(row.getSuccessCalls()),
                        rate(nvl(row.getSuccessCalls()), nvl(row.getCalls())),
                        (int) nvl(row.getAvgLatencyMs())))
                .toList();
        return new ModelCallOverviewResponse(from, to, totalCalls, successCalls,
                rate(successCalls, totalCalls), p95, avgLatency, byModel, errors, daily);
    }

    /** 用户侧最近 N 小时模型状态；调用量低于阈值标记样本不足 */
    public List<ModelStatusItem> userModelStatus(Long userId, int hours) {
        int safeHours = Math.min(Math.max(hours, 1), 720);
        LocalDateTime end = LocalDateTime.now();
        LocalDateTime start = end.minusHours(safeHours);
        List<ModelStatusRow> rows = mapper.statusByUser(userId, start, end);
        return rows.stream()
                .map(row -> {
                    long calls = nvl(row.getCalls());
                    long success = nvl(row.getSuccessCalls());
                    return new ModelStatusItem(row.getModelName(), row.getModelProfileId(),
                            calls, success, rate(success, calls),
                            (int) nvl(row.getAvgLatencyMs()), calls >= SAMPLE_THRESHOLD);
                })
                .toList();
    }

    private int p95(List<Integer> latencies) {
        if (latencies == null || latencies.isEmpty()) {
            return 0;
        }
        int index = (int) Math.ceil(latencies.size() * 0.95) - 1;
        index = Math.max(0, Math.min(index, latencies.size() - 1));
        return latencies.get(index);
    }

    private double rate(long success, long total) {
        if (total <= 0) {
            return 0;
        }
        return Math.round(success * 10000.0 / total) / 10000.0;
    }

    private int estimateTokens(int chars) {
        return chars <= 0 ? 0 : (int) Math.ceil(chars / CHARS_PER_TOKEN);
    }

    private long nvl(Long value) {
        return value == null ? 0L : value;
    }

    /** 调用结果快照：由包装客户端组装，服务只负责落库与聚合 */
    public record CallSnapshot(Long userId, Long runId, Long taskId, Long modelProfileId,
                               String provider, String modelName, String action, int latencyMs,
                               boolean success, int retryCount, Integer errorCode,
                               int inputChars, String inputHash, int promptChars,
                               int completionChars) {
    }
}
