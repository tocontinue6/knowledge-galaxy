import { http } from '@/request/http'
import type {
  PaperGraphDetail,
  PaperGraphEvidenceItem,
  PaperGraphEvidencePayload,
  PaperGraphNodeItem,
  PaperGraphNodeUpdatePayload,
  PaperGraphRelationItem,
  PaperGraphRelationUpdatePayload,
} from '@/types/paperGraph'
import type { TaskItem } from '@/types/task'

/** 发起单篇论文知识图谱解析任务（异步；已解析且属于项目的论文可用） */
export function requestPaperGraphDraft(projectId: number, paperId: number): Promise<TaskItem> {
  return http.post<TaskItem>(`/v1/projects/${projectId}/knowledge/graph/draft`, { paperId })
}

export interface PaperGraphConfirmPayload {
  needsConfirmation: boolean
}

/** 当前论文最新单篇图谱草稿详情；尚未生成草稿时返回 null */
export function fetchLatestPaperGraphDraft(
  projectId: number,
  paperId: number,
): Promise<PaperGraphDetail | null> {
  return http.get<PaperGraphDetail | null>(
    `/v1/projects/${projectId}/paper-graph/papers/${paperId}/drafts/latest`,
  )
}

/** 当前论文正式图谱详情；整图审核通过前返回 null */
export function fetchPaperGraphFormal(
  projectId: number,
  paperId: number,
): Promise<PaperGraphDetail | null> {
  return http.get<PaperGraphDetail | null>(
    `/v1/projects/${projectId}/paper-graph/papers/${paperId}/formal`,
  )
}

/** 编辑草稿节点（含待确认标记），未传字段保持原值 */
export function updatePaperGraphDraftNode(
  projectId: number,
  draftId: number,
  nodeId: number,
  payload: PaperGraphNodeUpdatePayload,
): Promise<PaperGraphNodeItem> {
  return http.put<PaperGraphNodeItem>(
    `/v1/projects/${projectId}/paper-graph/drafts/${draftId}/nodes/${nodeId}`,
    payload,
  )
}

/** 删除草稿节点及其子树、关联关系与证据，返回被删除的节点 ID 列表 */
export function deletePaperGraphDraftNode(
  projectId: number,
  draftId: number,
  nodeId: number,
): Promise<number[]> {
  return http.delete<number[]>(
    `/v1/projects/${projectId}/paper-graph/drafts/${draftId}/nodes/${nodeId}`,
  )
}

/** 确认或取消正式图谱节点待确认状态，自动保存并记录修改 */
export function updatePaperGraphFormalNode(
  projectId: number,
  paperId: number,
  nodeId: number,
  payload: PaperGraphConfirmPayload,
): Promise<PaperGraphNodeItem> {
  return http.put<PaperGraphNodeItem>(
    `/v1/projects/${projectId}/paper-graph/papers/${paperId}/formal/nodes/${nodeId}`,
    payload,
  )
}

/** 编辑草稿语义关联（含待确认标记），未传字段保持原值 */
export function updatePaperGraphDraftRelation(
  projectId: number,
  draftId: number,
  relationId: number,
  payload: PaperGraphRelationUpdatePayload,
): Promise<PaperGraphRelationItem> {
  return http.put<PaperGraphRelationItem>(
    `/v1/projects/${projectId}/paper-graph/drafts/${draftId}/relations/${relationId}`,
    payload,
  )
}

/** 删除草稿语义关联及其证据 */
export function deletePaperGraphDraftRelation(
  projectId: number,
  draftId: number,
  relationId: number,
): Promise<void> {
  return http.delete<void>(
    `/v1/projects/${projectId}/paper-graph/drafts/${draftId}/relations/${relationId}`,
  )
}

/** 编辑草稿证据（节点或关系） */
export function updatePaperGraphDraftEvidence(
  projectId: number,
  draftId: number,
  evidenceId: number,
  payload: PaperGraphEvidencePayload,
): Promise<PaperGraphEvidenceItem> {
  return http.put<PaperGraphEvidenceItem>(
    `/v1/projects/${projectId}/paper-graph/drafts/${draftId}/evidence/${evidenceId}`,
    payload,
  )
}

/** 删除草稿证据 */
export function deletePaperGraphDraftEvidence(
  projectId: number,
  draftId: number,
  evidenceId: number,
): Promise<void> {
  return http.delete<void>(
    `/v1/projects/${projectId}/paper-graph/drafts/${draftId}/evidence/${evidenceId}`,
  )
}

/** 确认或取消正式图谱语义关联待确认状态，自动保存并记录修改 */
export function updatePaperGraphFormalRelation(
  projectId: number,
  paperId: number,
  relationId: number,
  payload: PaperGraphConfirmPayload,
): Promise<PaperGraphRelationItem> {
  return http.put<PaperGraphRelationItem>(
    `/v1/projects/${projectId}/paper-graph/papers/${paperId}/formal/relations/${relationId}`,
    payload,
  )
}

/** 整图审核通过，将当前待审核草稿确立为正式图谱 */
export function approvePaperGraphDraft(
  projectId: number,
  draftId: number,
  note?: string,
): Promise<PaperGraphDetail> {
  const payload = note && note.trim() ? { note: note.trim() } : {}
  return http.post<PaperGraphDetail>(
    `/v1/projects/${projectId}/paper-graph/drafts/${draftId}/approve`,
    payload,
  )
}
