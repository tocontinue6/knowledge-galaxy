import { http } from '@/request/http'
import type { DashboardSummary } from '@/types/dashboard'

let cachedSummary: DashboardSummary | null = null
let cachedUserId: number | null | undefined = undefined
let inflight: Promise<DashboardSummary> | null = null

function resetIfUserChanged(userId?: number | null): void {
  if (userId === undefined) {
    return
  }
  const id = userId ?? null
  if (cachedUserId !== id) {
    cachedUserId = id
    cachedSummary = null
    inflight = null
  }
}

function requestSummary(): Promise<DashboardSummary> {
  if (inflight) {
    return inflight
  }
  const request = http
    .get<DashboardSummary>('/v1/dashboard/summary')
    .then((data) => {
      cachedSummary = data
      return data
    })
    .finally(() => {
      if (inflight === request) {
        inflight = null
      }
    })
  inflight = request
  return request
}

/** 预取工作台聚合数据：供启动体验并行加载，结果供工作台首屏复用 */
export function prefetchDashboardSummary(userId?: number | null): Promise<DashboardSummary> {
  resetIfUserChanged(userId)
  if (cachedSummary) {
    return Promise.resolve(cachedSummary)
  }
  return requestSummary()
}

/** 仪表盘聚合数据（MVP_PLAN 切片 2 接口） */
export function fetchDashboardSummary(
  force = false,
  userId?: number | null,
): Promise<DashboardSummary> {
  resetIfUserChanged(userId)
  if (force) {
    cachedSummary = null
    inflight = null
  }
  if (!force && cachedSummary) {
    return Promise.resolve(cachedSummary)
  }
  return requestSummary()
}
