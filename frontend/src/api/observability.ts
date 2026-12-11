import { http } from '@/request/http'
import type { ModelCallOverview, ModelStatusItem } from '@/types/observability'

/** 管理端模型调用看板 */
export function fetchModelCallOverview(from: string, to: string): Promise<ModelCallOverview> {
  return http.get<ModelCallOverview>('/v1/admin/model-calls/overview', { from, to })
}

/** 用户侧最近 N 小时模型状态 */
export function fetchModelStatus(hours = 24): Promise<ModelStatusItem[]> {
  return http.get<ModelStatusItem[]>('/v1/ai/model-status', { hours })
}

/** 管理端导出回答反馈 CSV */
export function exportFeedbackCsv(from: string, to: string): Promise<ArrayBuffer> {
  return http.download(`/v1/admin/feedback/export?from=${from}&to=${to}`)
}
