import { http } from '@/request/http'
import type { AgentRunDetail, ConfirmRunResult } from '@/types/assistant'

/** 运行详情：断线恢复时读取状态、已生成内容、引用与工具明细 */
export function fetchAgentRun(runId: number): Promise<AgentRunDetail> {
  return http.get<AgentRunDetail>(`/v1/agent/runs/${runId}`)
}

/** 停止生成：已生成内容保留 */
export function cancelAgentRun(runId: number): Promise<AgentRunDetail> {
  return http.post<AgentRunDetail>(`/v1/agent/runs/${runId}/cancel`)
}

/** 确认写操作：把等待确认的回答保存为待审核知识 */
export function confirmAgentRun(runId: number): Promise<ConfirmRunResult> {
  return http.post<ConfirmRunResult>(`/v1/agent/runs/${runId}/confirm`)
}
