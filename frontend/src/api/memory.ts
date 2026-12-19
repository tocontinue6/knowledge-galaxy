import { http } from '@/request/http'
import type {
  MemoryAcceptPayload,
  MemoryCandidate,
  MemoryCreatePayload,
  MemoryFeedback,
  MemoryListQuery,
  MemoryUpdatePayload,
  UserMemory,
} from '@/types/memory'

/** 个人记忆列表（仅本人），可按类型、作用范围、项目过滤 */
export function fetchMemories(query: MemoryListQuery = {}): Promise<UserMemory[]> {
  const params: Record<string, unknown> = {}
  if (query.memoryType) params.memoryType = query.memoryType
  if (query.scope) params.scope = query.scope
  if (query.projectId != null) params.projectId = query.projectId
  return http.get<UserMemory[]>('/v1/memories', params)
}

export function createMemory(payload: MemoryCreatePayload): Promise<UserMemory> {
  return http.post<UserMemory>('/v1/memories', payload)
}

export function updateMemory(id: number, payload: MemoryUpdatePayload): Promise<UserMemory> {
  return http.put<UserMemory>(`/v1/memories/${id}`, payload)
}

export function disableMemory(id: number): Promise<UserMemory> {
  return http.post<UserMemory>(`/v1/memories/${id}/disable`)
}

export function enableMemory(id: number): Promise<UserMemory> {
  return http.post<UserMemory>(`/v1/memories/${id}/enable`)
}

export function deleteMemory(id: number): Promise<null> {
  return http.delete<null>(`/v1/memories/${id}`)
}

/** 记忆变更历史（只追加） */
export function fetchMemoryFeedbacks(id: number): Promise<MemoryFeedback[]> {
  return http.get<MemoryFeedback[]>(`/v1/memories/${id}/feedbacks`)
}

/** 待确认候选记忆列表 */
export function fetchMemoryCandidates(): Promise<MemoryCandidate[]> {
  return http.get<MemoryCandidate[]>('/v1/memories/candidates')
}

/** 确认候选记忆：可先修改内容 */
export function acceptMemoryCandidate(
  id: number,
  payload: MemoryAcceptPayload = {},
): Promise<UserMemory> {
  return http.post<UserMemory>(`/v1/memories/candidates/${id}/accept`, payload)
}

export function rejectMemoryCandidate(id: number, note?: string): Promise<MemoryCandidate> {
  return http.post<MemoryCandidate>(`/v1/memories/candidates/${id}/reject`, { note: note ?? null })
}
