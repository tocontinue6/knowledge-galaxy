import { http } from '@/request/http'
import type {
  GraphImportPayload,
  GraphImportResult,
  GraphVersion,
  GraphVersionCompare,
  KnowledgeGraph,
  KnowledgeRelation,
  KnowledgeRelationCreatePayload,
  KnowledgeRelationUpdatePayload,
  RelationSuggestResult,
} from '@/types/graph'

/** 项目知识图谱：默认只含已确认关系，includePendingRelations 用于审核视图 */
export function fetchKnowledgeGraph(
  projectId: number,
  includePendingRelations = false,
): Promise<KnowledgeGraph> {
  return http.get<KnowledgeGraph>(`/v1/projects/${projectId}/knowledge/graph`, {
    includePendingRelations,
  })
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

/** 创建知识图谱版本快照 */
export function createGraphVersion(
  projectId: number,
  changeNote?: string | null,
): Promise<GraphVersion> {
  return http.post<GraphVersion>(`/v1/projects/${projectId}/knowledge/graph/versions`, {
    changeNote: changeNote ?? null,
  })
}

/** 知识图谱版本列表 */
export function fetchGraphVersions(projectId: number): Promise<GraphVersion[]> {
  return http.get<GraphVersion[]>(`/v1/projects/${projectId}/knowledge/graph/versions`)
}

/** 对比两个图谱版本 */
export function compareGraphVersions(
  projectId: number,
  fromId: number,
  toId: number,
): Promise<GraphVersionCompare> {
  return http.get<GraphVersionCompare>(
    `/v1/projects/${projectId}/knowledge/graph/versions/compare`,
    { fromId, toId },
  )
}

/** 恢复到指定图谱版本（后端会先自动备份当前图谱） */
export function restoreGraphVersion(
  projectId: number,
  versionId: number,
): Promise<GraphVersion> {
  return http.post<GraphVersion>(
    `/v1/projects/${projectId}/knowledge/graph/versions/${versionId}/restore`,
  )
}
