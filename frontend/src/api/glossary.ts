import { http } from '@/request/http'
import type {
  GlossaryCorrectionInput,
  GlossaryInput,
  GlossaryItem,
  GlossaryStatus,
} from '@/types/glossary'

/** 项目术语列表，可按关键词与状态筛选 */
export function fetchGlossary(
  projectId: number,
  query: { keyword?: string; status?: GlossaryStatus } = {},
): Promise<GlossaryItem[]> {
  const params: Record<string, unknown> = {}
  if (query.keyword?.trim()) {
    params.keyword = query.keyword.trim()
  }
  if (query.status) {
    params.status = query.status
  }
  return http.get<GlossaryItem[]>(`/v1/projects/${projectId}/glossary`, params)
}

/** 新增术语：同项目归一后重复返回 42200 */
export function createGlossaryTerm(
  projectId: number,
  payload: GlossaryInput,
): Promise<GlossaryItem> {
  return http.post<GlossaryItem>(`/v1/projects/${projectId}/glossary`, payload)
}

export function updateGlossaryTerm(
  projectId: number,
  id: number,
  payload: GlossaryInput,
): Promise<GlossaryItem> {
  return http.put<GlossaryItem>(`/v1/projects/${projectId}/glossary/${id}`, payload)
}

export function deleteGlossaryTerm(projectId: number, id: number): Promise<null> {
  return http.delete<null>(`/v1/projects/${projectId}/glossary/${id}`)
}

/** 人工纠正重述结果，回写术语表并记录审计 */
export function correctGlossaryTerm(
  projectId: number,
  id: number,
  payload: GlossaryCorrectionInput,
): Promise<GlossaryItem> {
  return http.post<GlossaryItem>(`/v1/projects/${projectId}/glossary/${id}/corrections`, payload)
}
