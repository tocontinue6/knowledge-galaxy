import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type { ReportItem, ReportResourceType, ReportStatus } from '@/types/moderation'

/** 提交举报 */
export function createReport(payload: {
  resourceType: ReportResourceType
  resourceId: number
  reason: string
  description?: string | null
}): Promise<ReportItem> {
  return http.post<ReportItem>('/v1/reports', payload)
}

/** 我的举报 */
export function fetchMyReports(query: {
  pageNum: number
  pageSize: number
}): Promise<PageResult<ReportItem>> {
  return http.get<PageResult<ReportItem>>('/v1/reports/mine', query)
}

/** 管理端举报列表 */
export function fetchAdminReports(query: {
  status?: ReportStatus | ''
  pageNum: number
  pageSize: number
}): Promise<PageResult<ReportItem>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  if (query.status) {
    params.status = query.status
  }
  return http.get<PageResult<ReportItem>>('/v1/admin/reports', params)
}

/** 管理员处理举报 */
export function handleReport(
  id: number,
  payload: { action: 'TAKE_DOWN' | 'DISMISS'; note: string },
): Promise<ReportItem> {
  return http.post<ReportItem>(`/v1/admin/reports/${id}/handle`, payload)
}
