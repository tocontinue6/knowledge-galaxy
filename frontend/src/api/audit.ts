import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type { AuditLogItem, AuditLogQuery } from '@/types/settings'

/** 审计日志查询（ADMIN） */
export function fetchAuditLogs(query: AuditLogQuery): Promise<PageResult<AuditLogItem>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  if (query.userId) {
    params.userId = query.userId
  }
  if (query.action?.trim()) {
    params.action = query.action.trim()
  }
  if (query.targetType) {
    params.targetType = query.targetType
  }
  if (query.targetId) {
    params.targetId = query.targetId
  }
  if (query.from) {
    params.from = query.from
  }
  if (query.to) {
    params.to = query.to
  }
  return http.get<PageResult<AuditLogItem>>('/v1/admin/audit-logs', params)
}
