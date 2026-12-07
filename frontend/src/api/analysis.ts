import { http } from '@/request/http'
import type { ComparePayload, CompareResult, PaperSummary } from '@/types/analysis'
import type { TaskItem } from '@/types/task'

/** 发起结构化摘要：异步任务，返回的任务对象用于轮询状态 */
export function requestSummary(paperId: number): Promise<TaskItem> {
  return http.post<TaskItem>(`/v1/papers/${paperId}/analysis`)
}

/** 查询最新摘要：尚未生成时后端返回 404 / 40400 */
export function fetchSummary(paperId: number): Promise<PaperSummary> {
  return http.get<PaperSummary>(`/v1/papers/${paperId}/analysis`)
}

/** 多文献比较：2-4 篇，未解析或无权限的文献在 excluded 中列出 */
export function comparePapers(paperIds: number[]): Promise<CompareResult> {
  const payload: ComparePayload = { paperIds }
  return http.post<CompareResult>('/v1/papers/compare', payload)
}
