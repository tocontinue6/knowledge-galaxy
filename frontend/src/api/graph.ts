import { http } from '@/request/http'
import type { BatchReviewAction, BatchReviewResult } from '@/types/knowledge'
import type { TaskItem } from '@/types/task'
import type {
  CrossPaperExploreResult,
  GraphImportPayload,
  GraphImportResult,
  GraphQueryOptions,
  KnowledgeGraph,
  KnowledgeRelation,
  KnowledgeRelationCreatePayload,
  KnowledgeRelationDetail,
  KnowledgeRelationUpdatePayload,
  RelationSuggestResult,
} from '@/types/graph'

/** 项目知识图谱：按视图与筛选条件查询节点、关系与统计 */
export function fetchKnowledgeGraph(
  projectId: number,
  options: GraphQueryOptions = {},
): Promise<KnowledgeGraph> {
  return http.get<KnowledgeGraph>(`/v1/projects/${projectId}/knowledge/graph`, {
    includePendingRelations: options.includePendingRelations ?? false,
    view: options.view,
    keyword: options.keyword || undefined,
    paperId: options.paperId ?? undefined,
    knowledgeType: options.knowledgeType || undefined,
    relationType: options.relationType || undefined,
    reviewStatus: options.reviewStatus || undefined,
    nodeId: options.nodeId ?? undefined,
    depth: options.depth,
    limit: options.limit,
  })
}

/** 指定实体出现的图谱视图（跨图谱跳转复用同一实体 ID） */
export function fetchKnowledgeGraphViews(knowledgeId: number): Promise<string[]> {
  return http.get<string[]>(`/v1/knowledge/${knowledgeId}/graph-views`)
}

/** 跨论文探索：按明确关系分组，不做语义相似推断 */
export function fetchCrossPaperExplore(
  projectId: number,
  knowledgeId: number,
): Promise<CrossPaperExploreResult> {
  return http.get<CrossPaperExploreResult>(
    `/v1/projects/${projectId}/knowledge/cross-paper`,
    { knowledgeId },
  )
}

/** 关系详情：来源论文与多条原文证据 */
export function fetchKnowledgeRelationDetail(
  relationId: number,
): Promise<KnowledgeRelationDetail> {
  return http.get<KnowledgeRelationDetail>(`/v1/knowledge/relations/${relationId}`)
}

/** 项目知识关系列表，可按审核状态过滤 */
export function fetchProjectRelations(
  projectId: number,
  reviewStatus?: string,
): Promise<KnowledgeRelation[]> {
  return http.get<KnowledgeRelation[]>(`/v1/projects/${projectId}/knowledge/relations`, {
    reviewStatus: reviewStatus || undefined,
  })
}

/** 手工创建知识关系（直接生效） */
export function createKnowledgeRelation(
  projectId: number,
  payload: KnowledgeRelationCreatePayload,
): Promise<KnowledgeRelation> {
  return http.post<KnowledgeRelation>(`/v1/projects/${projectId}/knowledge/relations`, payload)
}

/** AI 推荐知识关系（候选关系默认待审核） */
export function suggestKnowledgeRelations(projectId: number): Promise<RelationSuggestResult> {
  return http.post<RelationSuggestResult>(`/v1/projects/${projectId}/knowledge/relations/suggest`)
}

/** 导入知识图谱（JSON 节点与关系） */
export function importKnowledgeGraph(
  projectId: number,
  payload: GraphImportPayload,
): Promise<GraphImportResult> {
  return http.post<GraphImportResult>(`/v1/projects/${projectId}/knowledge/graph/import`, payload)
}

/** 单条知识的直接关联关系 */
export function fetchKnowledgeRelations(knowledgeId: number): Promise<KnowledgeRelation[]> {
  return http.get<KnowledgeRelation[]>(`/v1/knowledge/${knowledgeId}/relations`)
}

export function updateKnowledgeRelation(
  relationId: number,
  payload: KnowledgeRelationUpdatePayload,
): Promise<KnowledgeRelation> {
  return http.put<KnowledgeRelation>(`/v1/knowledge/relations/${relationId}`, payload)
}

export function deleteKnowledgeRelation(relationId: number): Promise<null> {
  return http.delete<null>(`/v1/knowledge/relations/${relationId}`)
}

export function approveKnowledgeRelation(
  relationId: number,
  note?: string | null,
): Promise<KnowledgeRelation> {
  return http.post<KnowledgeRelation>(`/v1/knowledge/relations/${relationId}/approve`, {
    note: note ?? null,
  })
}

export function rejectKnowledgeRelation(
  relationId: number,
  note: string,
): Promise<KnowledgeRelation> {
  return http.post<KnowledgeRelation>(`/v1/knowledge/relations/${relationId}/reject`, { note })
}

/** 批量审核候选关系：只处理待审核关系，驳回必须填写原因 */
export function batchReviewKnowledgeRelations(
  projectId: number,
  ids: number[],
  action: BatchReviewAction,
  note?: string | null,
): Promise<BatchReviewResult> {
  return http.post<BatchReviewResult>(
    `/v1/projects/${projectId}/knowledge/relations/batch-review`,
    { ids, action, note: note ?? null },
  )
}

/** 手动发起知识图谱草稿生成（AI 抽取 + 去重 + 候选关系） */
export function requestGraphDraft(projectId: number, paperId: number): Promise<TaskItem> {
  return http.post<TaskItem>(`/v1/projects/${projectId}/knowledge/graph/draft`, { paperId })
}
