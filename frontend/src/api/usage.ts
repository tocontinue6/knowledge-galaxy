import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type {
  UsageEstimateResult,
  UsageQuery,
  UsageRunItem,
  UsageSummary,
} from '@/types/usage'

function toParams(query: UsageQuery): Record<string, unknown> {
  const params: Record<string, unknown> = { from: query.from, to: query.to }
  if (query.projectId) {
    params.projectId = query.projectId
  }
  if (query.modelName) {
    params.modelName = query.modelName
  }
  if (query.billSource) {
    params.billSource = query.billSource
  }
  return params
}

/** 用量汇总：按时间/项目/模型 */
export function fetchUsageSummary(query: UsageQuery): Promise<UsageSummary> {
  return http.get<UsageSummary>('/v1/usage/summary', toParams(query))
}

/** 用量账单明细（分页） */
export function fetchUsageRuns(
  query: UsageQuery,
  pageNum: number,
  pageSize: number,
): Promise<PageResult<UsageRunItem>> {
  return http.get<PageResult<UsageRunItem>>('/v1/usage/runs', {
    ...toParams(query),
    pageNum,
    pageSize,
  })
}

/** 导出 CSV：返回二进制，由页面触发下载 */
export function exportUsageCsv(query: UsageQuery): Promise<ArrayBuffer> {
  const search = new URLSearchParams()
  const params = toParams(query)
  Object.entries(params).forEach(([key, value]) => {
    search.set(key, String(value))
  })
  return http.download(`/v1/usage/export?${search.toString()}`)
}

/** 发送前用量预估：action=CHAT，text 为输入内容 */
export function estimateChatUsage(
  text: string,
  modelProfileId: number | null,
): Promise<UsageEstimateResult> {
  return http.post<UsageEstimateResult>('/v1/agent/usage/estimate', {
    action: 'CHAT',
    selection: { text },
    modelProfileId: modelProfileId || null,
  })
}
