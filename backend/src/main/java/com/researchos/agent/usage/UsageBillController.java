package com.researchos.agent.usage;

import com.researchos.agent.usage.dto.UsageRunItem;
import com.researchos.agent.usage.dto.UsageSummaryResponse;
import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 用户用量账单接口：汇总、明细与 CSV 导出，均按当前登录用户隔离。
 */
@Tag(name = "用量账单")
@RestController
@RequestMapping("/api/v1/usage")
public class UsageBillController {

    private final UsageBillService usageBillService;

    public UsageBillController(UsageBillService usageBillService) {
        this.usageBillService = usageBillService;
    }

    @Operation(summary = "用量汇总（按时间/项目/模型）")
    @WebLog
    @GetMapping("/summary")
    public Result<UsageSummaryResponse> summary(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) String modelName) {
        DateRange range = range(from, to);
        return Result.success(usageBillService.summary(principal.userId(), range.from(),
                range.to(), projectId, modelName));
    }

    @Operation(summary = "用量账单明细（每次运行一行）")
    @WebLog
    @GetMapping("/runs")
    public Result<PageResult<UsageRunItem>> runs(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) String modelName,
            @RequestParam(required = false) String billSource,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        DateRange range = range(from, to);
        return Result.success(usageBillService.runs(principal.userId(), range.from(), range.to(),
                projectId, modelName, billSource, pageNum, pageSize));
    }

    @Operation(summary = "导出用量账单 CSV")
    @WebLog
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) String modelName,
            @RequestParam(required = false) String billSource) {
        DateRange range = range(from, to);
        byte[] content = usageBillService.exportCsv(principal.userId(), range.from(), range.to(),
                projectId, modelName, billSource);
        String fileName = "ai-usage-" + range.from() + "-" + range.to() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(fileName).build().toString())
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(content);
    }

    /** 默认查询当月；日期倒置按参数错误处理 */
    private DateRange range(LocalDate from, LocalDate to) {
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.withDayOfMonth(1) : from;
        if (start.isAfter(end)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "开始日期不能晚于结束日期");
        }
        return new DateRange(start, end);
    }

    private record DateRange(LocalDate from, LocalDate to) {
    }
}
