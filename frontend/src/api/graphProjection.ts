import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type {
  GraphOutboxEventQuery,
  GraphOutboxEventRow,
  GraphProjectionQuery,
  GraphProjectionRow,
  GraphReconcileResult,
  GraphRouteLogQuery,
  GraphRouteLogRow,
} from '@/types/graphProjection'

/** 项目投影状态列表（ADMIN） */
export function fetchGraphProjections(
  query: GraphProjectionQuery,
): Promise<PageResult<GraphProjectionRow>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  if (query.status) {
    params.status = query.status
  }
  return http.get<PageResult<GraphProjectionRow>>('/v1/admin/graph-projection/projects', params)
}

/** 单项目投影详情（ADMIN） */
export function fetchGraphProjection(projectId: number): Promise<GraphProjectionRow> {
  return http.get<GraphProjectionRow>(`/v1/admin/graph-projection/projects/${projectId}`)
}

/** 项目级重建：清空项目子图后全量回填（ADMIN） */
export function rebuildGraphProjection(projectId: number): Promise<GraphProjectionRow> {
  return http.post<GraphProjectionRow>(`/v1/admin/graph-projection/projects/${projectId}/rebuild`)
}

/** 项目级对账：差异回 MySQL 重投影（ADMIN） */
export function reconcileGraphProjection(projectId: number): Promise<GraphReconcileResult> {
  return http.post<GraphReconcileResult>(`/v1/admin/graph-projection/projects/${projectId}/reconcile`)
}

/** 失败/死信投影事件列表（ADMIN），status 为空时后端返回失败与死信 */
export function fetchGraphOutboxEvents(
  query: GraphOutboxEventQuery,
): Promise<PageResult<GraphOutboxEventRow>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  if (query.status) {
    params.status = query.status
  }
  if (query.projectId) {
    params.projectId = query.projectId
  }
  return http.get<PageResult<GraphOutboxEventRow>>('/v1/admin/graph-projection/events', params)
}

/** 重放单条失败/死信事件（按批次整体重放，ADMIN） */
export function replayGraphOutboxEvent(id: number): Promise<GraphOutboxEventRow> {
  return http.post<GraphOutboxEventRow>(`/v1/admin/graph-projection/events/${id}/replay`)
}

/** 图查询路由与回退日志（ADMIN） */
export function fetchGraphRouteLogs(
  query: GraphRouteLogQuery,
): Promise<PageResult<GraphRouteLogRow>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  if (query.projectId) {
    params.projectId = query.projectId
  }
  return http.get<PageResult<GraphRouteLogRow>>('/v1/admin/graph-projection/route-logs', params)
}

/** 全局紧急回退开关（ADMIN），开启后所有项目强制走 MySQL */
export function updateGraphEmergencyFallback(
  enabled: boolean,
): Promise<{ key: string; enabled: boolean }> {
  return http.post<{ key: string; enabled: boolean }>(
    '/v1/admin/graph-projection/emergency-fallback',
    { enabled },
  )
}
