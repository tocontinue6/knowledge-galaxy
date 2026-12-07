import { http } from '@/request/http'
import type { CorrectionHistoryItem } from '@/types/correction'
import type {
  ResearchGap,
  ResearchGapCreatePayload,
  ResearchGapUpdatePayload,
} from '@/types/insight'

/** 项目科研空白列表 */
export function fetchProjectGaps(projectId: number, status?: string): Promise<ResearchGap[]> {
  return http.get<ResearchGap[]>(`/v1/projects/${projectId}/research-gaps`, {
    status: status || undefined,
  })
}

/** 运行科研空白分析，返回本次新生成的候选空白 */
export function analyzeResearchGaps(projectId: number): Promise<ResearchGap[]> {
  return http.post<ResearchGap[]>(`/v1/projects/${projectId}/research-gaps/analyze`)
}

/** 手工记录科研空白 */
export function createResearchGap(
  projectId: number,
  payload: ResearchGapCreatePayload,
): Promise<ResearchGap> {
  return http.post<ResearchGap>(`/v1/projects/${projectId}/research-gaps`, payload)
}

export function fetchResearchGap(id: number): Promise<ResearchGap> {
  return http.get<ResearchGap>(`/v1/research-gaps/${id}`)
}

export function updateResearchGap(
  id: number,
  payload: ResearchGapUpdatePayload,
): Promise<ResearchGap> {
  return http.put<ResearchGap>(`/v1/research-gaps/${id}`, payload)
}

export function deleteResearchGap(id: number): Promise<null> {
  return http.delete<null>(`/v1/research-gaps/${id}`)
}

/** 科研空白人工纠错历史 */
export function fetchResearchGapHistory(id: number): Promise<CorrectionHistoryItem[]> {
  return http.get<CorrectionHistoryItem[]>(`/v1/research-gaps/${id}/history`)
}

export function approveResearchGap(id: number, note?: string | null): Promise<ResearchGap> {
  return http.post<ResearchGap>(`/v1/research-gaps/${id}/approve`, { note: note ?? null })
}

export function rejectResearchGap(id: number, note: string): Promise<ResearchGap> {
  return http.post<ResearchGap>(`/v1/research-gaps/${id}/reject`, { note })
}

export function archiveResearchGap(id: number): Promise<ResearchGap> {
  return http.post<ResearchGap>(`/v1/research-gaps/${id}/archive`)
}
