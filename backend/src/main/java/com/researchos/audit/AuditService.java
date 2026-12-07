package com.researchos.audit;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.dto.OperationLogResponse;
import com.researchos.audit.mapper.OperationLogArchiveMapper;
import com.researchos.audit.mapper.OperationLogMapper;
import com.researchos.common.result.PageResult;
import com.researchos.common.util.JsonUtils;
import com.researchos.common.util.RequestIps;
import com.researchos.common.util.TraceIdHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 审计日志用例：写入、管理员查询（主表与归档表）。
 * 写入失败只告警不阻断业务，避免审计组件成为单点故障。
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);
    private static final int MAX_PAGE_SIZE = 100;

    private final OperationLogMapper operationLogMapper;
    private final OperationLogArchiveMapper archiveMapper;

    public AuditService(OperationLogMapper operationLogMapper,
                        OperationLogArchiveMapper archiveMapper) {
        this.operationLogMapper = operationLogMapper;
        this.archiveMapper = archiveMapper;
    }

    public void record(Long actorId, String action, String targetType, Long targetId,
                       Map<String, Object> detail) {
        try {
            OperationLog row = new OperationLog();
            row.setActorId(actorId);
            row.setAction(action);
            row.setTargetType(targetType);
            row.setTargetId(targetId);
            row.setDetail(detail == null ? null : JsonUtils.toJson(detail));
            row.setTraceId(TraceIdHolder.get());
            row.setIp(resolveIp());
            operationLogMapper.insert(row);
        } catch (RuntimeException ex) {
            log.warn("审计日志写入失败 action={} cause={}", action, ex.getMessage());
        }
    }

    /**
     * @param archived true 查询已归档的历史日志，false 查询在线主表
     */
    public PageResult<OperationLogResponse> list(Long userId, String action, String targetType,
                                                 Long targetId, LocalDate from, LocalDate to,
                                                 int pageNum, int pageSize, boolean archived) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        if (archived) {
            QueryWrapper<OperationLogArchive> wrapper = new QueryWrapper<>();
            applyFilters(wrapper, userId, action, targetType, targetId, from, to);
            Page<OperationLogArchive> page = archiveMapper.selectPage(
                    new Page<>(safePageNum, safePageSize), wrapper);
            return new PageResult<>(page.getRecords().stream().map(this::toResponse).toList(),
                    page.getTotal(), safePageNum, safePageSize);
        }
        QueryWrapper<OperationLog> wrapper = new QueryWrapper<>();
        applyFilters(wrapper, userId, action, targetType, targetId, from, to);
        Page<OperationLog> page = operationLogMapper.selectPage(
                new Page<>(safePageNum, safePageSize), wrapper);
        return new PageResult<>(page.getRecords().stream().map(this::toResponse).toList(),
                page.getTotal(), safePageNum, safePageSize);
    }

    private <T> void applyFilters(QueryWrapper<T> wrapper, Long userId, String action,
                                  String targetType, Long targetId, LocalDate from, LocalDate to) {
        wrapper.eq(userId != null, "actor_id", userId)
                .eq(targetType != null && !targetType.isBlank(), "target_type", targetType)
                .eq(targetId != null, "target_id", targetId)
                .like(action != null && !action.isBlank(), "action", action)
                .orderByDesc("id");
        if (from != null) {
            wrapper.ge("created_at", from.atStartOfDay());
        }
        if (to != null) {
            wrapper.lt("created_at", to.plusDays(1).atStartOfDay());
        }
    }

    private OperationLogResponse toResponse(OperationLog row) {
        return new OperationLogResponse(row.getId(), row.getActorId(), row.getAction(),
                row.getTargetType(), row.getTargetId(), row.getDetail(), row.getIp(),
                row.getTraceId(), row.getCreatedAt());
    }

    private String resolveIp() {
        ServletRequestAttributes attributes =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        return attributes == null ? null : RequestIps.of(attributes.getRequest());
    }
}
