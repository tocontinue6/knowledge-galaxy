import { http } from '@/request/http'
import type {
  PaperMainlineDetail,
  PaperMainlineEdgePayload,
  PaperMainlineNodePayload,
  PaperMainlineVersionItem,
} from '@/types/paperMainline'
import type { TaskItem } from '@/types/task'

const base = (projectId: number) => `/v1/projects/${projectId}/paper-mainline`

/** 当前论文研究主线详情；尚未生成或从未生成时返回 null */
export function fetchPaperMainline(
  projectId: number,
  paperId: number,
): Promise<PaperMainlineDetail | null> {
  return http.get<PaperMainlineDetail | null>(`${base(projectId)}/papers/${paperId}`)
}

/** 用户主动发起研究主线生成任务（异步；需已有正式图谱） */
export function requestPaperMainlineGeneration(
  projectId: number,
  paperId: number,
): Promise<TaskItem> {
  return http.post<TaskItem>(`${base(projectId)}/papers/${paperId}/generate`, {})
}

/** 研究主线版本列表 */
export function fetchPaperMainlineVersions(
  projectId: number,
  paperId: number,
): Promise<PaperMainlineVersionItem[]> {
  return http.get<PaperMainlineVersionItem[]>(`${base(projectId)}/papers/${paperId}/versions`)
}

/** 恢复旧版本（切换当前生效版本，不覆盖历史） */
export function restorePaperMainlineVersion(
  projectId: number,
  paperId: number,
  versionId: number,
): Promise<PaperMainlineDetail> {
  return http.post<PaperMainlineDetail>(
    `${base(projectId)}/papers/${paperId}/versions/${versionId}/restore`,
    {},
  )
}

export function createPaperMainlineNode(
  projectId: number,
  mainlineId: number,
  payload: PaperMainlineNodePayload,
): Promise<PaperMainlineDetail> {
  return http.post<PaperMainlineDetail>(`${base(projectId)}/mainlines/${mainlineId}/nodes`, payload)
}

export function updatePaperMainlineNode(
  projectId: number,
  mainlineId: number,
  nodeId: number,
  payload: PaperMainlineNodePayload,
): Promise<PaperMainlineDetail> {
  return http.put<PaperMainlineDetail>(
    `${base(projectId)}/mainlines/${mainlineId}/nodes/${nodeId}`,
    payload,
  )
}

export function deletePaperMainlineNode(
  projectId: number,
  mainlineId: number,
  nodeId: number,
): Promise<PaperMainlineDetail> {
  return http.delete<PaperMainlineDetail>(
    `${base(projectId)}/mainlines/${mainlineId}/nodes/${nodeId}`,
  )
}

export function createPaperMainlineEdge(
  projectId: number,
  mainlineId: number,
  payload: PaperMainlineEdgePayload,
): Promise<PaperMainlineDetail> {
  return http.post<PaperMainlineDetail>(`${base(projectId)}/mainlines/${mainlineId}/edges`, payload)
}

export function deletePaperMainlineEdge(
  projectId: number,
  mainlineId: number,
  edgeId: number,
): Promise<PaperMainlineDetail> {
  return http.delete<PaperMainlineDetail>(
    `${base(projectId)}/mainlines/${mainlineId}/edges/${edgeId}`,
  )
}
