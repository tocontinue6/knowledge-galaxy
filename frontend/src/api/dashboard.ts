import { http } from '@/request/http'
import type { DashboardSummary } from '@/types/dashboard'

/** 仪表盘聚合数据（MVP_PLAN 切片 2 接口） */
export function fetchDashboardSummary(): Promise<DashboardSummary> {
  return http.get<DashboardSummary>('/v1/dashboard/summary')
}
