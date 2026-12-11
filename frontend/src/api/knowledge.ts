import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type { CorrectionHistoryItem } from '@/types/correction'
import type { TaskItem } from '@/types/task'
import type {
  BatchReviewAction,
  BatchReviewResult,
  KnowledgeCreatePayload,
  KnowledgeDuplicateItem,
  KnowledgeItem,
  KnowledgeListQuery,
  KnowledgeSource,
  KnowledgeUpdatePayload,
} from '@/types/knowledge'

/** 把查询条件转换为请求参数，空字符串与缺省值不传，保持与后端可选参数一致 */
function toListParams(query: KnowledgeListQuery): Record<string, unknown> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  const keyword = query.keyword?.trim()
  if (keyword) {
    params.keyword = keyword
  }
  if (query.knowledgeType) {
    params.knowledgeType = query.knowledgeType
  }
  if (query.reviewStatus) {
    params.reviewStatus = query.reviewStatus
  }
  return params
}

/** 项目知识列表 */
export function fetchProjectKnowledge(
  projectId: number,
  query: KnowledgeListQuery,
): Promise<PageResult<KnowledgeItem>> {
  return http.get<PageResult<KnowledgeItem>>(
    `/v1/projects/${projectId}/knowledge`,
    toListParams(query),
  )
}

/** 全局知识列表：汇总当前用户所有项目的知识，可按项目过滤 */
export function fetchGlobalKnowledge(query: KnowledgeListQuery): Promise<PageResult<KnowledgeItem>> {
  const params = toListParams(query)
  if (query.projectId) {
    params.projectId = query.projectId
  }
  return http.get<PageResult<KnowledgeItem>>('/v1/knowledge', params)
}

/** 手工新建知识：后端固定 sourceType=MANUAL、reviewStatus=PENDING */
export function createKnowledge(
  projectId: number,
  payload: KnowledgeCreatePayload,
): Promise<KnowledgeItem> {
  return http.post<KnowledgeItem>(`/v1/projects/${projectId}/knowledge`, payload)
}

/** 从项目内已解析文献抽取候选知识，返回异步任务对象 */
export function requestKnowledgeExtraction(
  projectId: number,
  paperId: number,
): Promise<TaskItem> {
  return http.post<TaskItem>(`/v1/projects/${projectId}/knowledge/extract`, { paperId })
}

/** 知识详情，含来源证据 */
export function fetchKnowledge(knowledgeId: number): Promise<KnowledgeItem> {
  return http.get<KnowledgeItem>(`/v1/knowledge/${knowledgeId}`)
}

/** 编辑知识内容 */
export function updateKnowledge(
  knowledgeId: number,
  payload: KnowledgeUpdatePayload,
): Promise<KnowledgeItem> {
  return http.put<KnowledgeItem>(`/v1/knowledge/${knowledgeId}`, payload)
}

/** 删除知识，同时软删其来源证据 */
export function deleteKnowledge(knowledgeId: number): Promise<null> {
  return http.delete<null>(`/v1/knowledge/${knowledgeId}`)
}

/** 审核通过，note 可空 */
export function approveKnowledge(
  knowledgeId: number,
  note?: string | null,
): Promise<KnowledgeItem> {
  return http.post<KnowledgeItem>(`/v1/knowledge/${knowledgeId}/approve`, { note: note ?? null })
}

/** 审核驳回，note 必填，后端缺失时返回 42200 */
export function rejectKnowledge(knowledgeId: number, note: string): Promise<KnowledgeItem> {
  return http.post<KnowledgeItem>(`/v1/knowledge/${knowledgeId}/reject`, { note })
}

/** 知识来源证据列表 */
export function fetchKnowledgeSources(knowledgeId: number): Promise<KnowledgeSource[]> {
  return http.get<KnowledgeSource[]>(`/v1/knowledge/${knowledgeId}/sources`)
}

/** 知识人工纠错历史 */
export function fetchKnowledgeHistory(knowledgeId: number): Promise<CorrectionHistoryItem[]> {
  return http.get<CorrectionHistoryItem[]>(`/v1/knowledge/${knowledgeId}/history`)
}

/** 批量审核知识：只处理待审核条目，驳回必须填写原因 */
export function batchReviewKnowledge(
  projectId: number,
  ids: number[],
  action: BatchReviewAction,
  note?: string | null,
): Promise<BatchReviewResult> {
  return http.post<BatchReviewResult>(`/v1/projects/${projectId}/knowledge/batch-review`, {
    ids,
    action,
    note: note ?? null,
  })
}

/** 重复知识候选：status=MERGED 时返回已合并节点 */
export function fetchKnowledgeDuplicates(
  projectId: number,
  status?: string,
): Promise<KnowledgeDuplicateItem[]> {
  return http.get<KnowledgeDuplicateItem[]>(
    `/v1/projects/${projectId}/knowledge/duplicates`,
    status ? { status } : undefined,
  )
}

/** 确认重复知识合并到主节点 */
export function confirmKnowledgeDuplicate(knowledgeId: number): Promise<KnowledgeItem> {
  return http.post<KnowledgeItem>(`/v1/knowledge/${knowledgeId}/dedup/confirm`)
}

/** 保留独立节点，清除重复指向 */
export function dismissKnowledgeDuplicate(knowledgeId: number): Promise<KnowledgeItem> {
  return http.post<KnowledgeItem>(`/v1/knowledge/${knowledgeId}/dedup/dismiss`)
}

/** 撤销重复知识合并 */
export function undoKnowledgeDuplicateMerge(knowledgeId: number): Promise<KnowledgeItem> {
  return http.post<KnowledgeItem>(`/v1/knowledge/${knowledgeId}/dedup/undo`)
}
