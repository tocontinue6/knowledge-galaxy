import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type {
  KnowledgeBaseOverview,
  ProjectGraphBuildRequest,
  ProjectGraphBuildResponse,
  ProjectGraphMergeCandidate,
  ProjectGraphNode,
  ProjectGraphNodeUpdatePayload,
  ProjectGraphPaper,
  ProjectGraphRelation,
  ProjectGraphRelationUpdatePayload,
  ProjectGraphSummary,
  ProjectGraphUpdateSuggestion,
  ProjectGraphVersion,
  ProjectGraphVersionCompare,
  ProjectGraphVersionGraph,
} from '@/types/projectGraph'

/** 项目知识库积累统计与状态 */
export function fetchKnowledgeBaseOverview(projectId: number): Promise<KnowledgeBaseOverview> {
  return http.get<KnowledgeBaseOverview>(`/v1/projects/${projectId}/knowledge-base/overview`)
}

/** 项目图谱摘要 */
export function fetchProjectGraphSummary(projectId: number): Promise<ProjectGraphSummary> {
  return http.get<ProjectGraphSummary>(`/v1/projects/${projectId}/project-graph`)
}

/** 项目图谱可选论文列表 */
export function fetchProjectGraphPapers(projectId: number): Promise<ProjectGraphPaper[]> {
  return http.get<ProjectGraphPaper[]>(`/v1/projects/${projectId}/project-graph/papers`)
}

/** 发起项目图谱构建（V1.0 仅 FULL） */
export function requestProjectGraphBuild(
  projectId: number,
  payload: ProjectGraphBuildRequest,
): Promise<ProjectGraphBuildResponse> {
  return http.post<ProjectGraphBuildResponse>(`/v1/projects/${projectId}/project-graph/builds`, payload)
}

/** 项目图谱版本列表 */
export function fetchProjectGraphVersions(
  projectId: number,
  pageNum = 1,
  pageSize = 20,
): Promise<PageResult<ProjectGraphVersion>> {
  return http.get<PageResult<ProjectGraphVersion>>(`/v1/projects/${projectId}/project-graph/versions`, {
    pageNum,
    pageSize,
  })
}

/** 版本图谱数据 */
export function fetchProjectGraphVersionGraph(
  projectId: number,
  versionId: number,
): Promise<ProjectGraphVersionGraph> {
  return http.get<ProjectGraphVersionGraph>(
    `/v1/projects/${projectId}/project-graph/versions/${versionId}/graph`,
  )
}

/** 编辑/确认/拒绝草稿节点 */
export function updateProjectGraphNode(
  projectId: number,
  versionId: number,
  nodeId: number,
  payload: ProjectGraphNodeUpdatePayload,
): Promise<ProjectGraphNode> {
  return http.put<ProjectGraphNode>(
    `/v1/projects/${projectId}/project-graph/versions/${versionId}/nodes/${nodeId}`,
    payload,
  )
}

/** 编辑/确认/拒绝草稿关系 */
export function updateProjectGraphRelation(
  projectId: number,
  versionId: number,
  relationId: number,
  payload: ProjectGraphRelationUpdatePayload,
): Promise<ProjectGraphRelation> {
  return http.put<ProjectGraphRelation>(
    `/v1/projects/${projectId}/project-graph/versions/${versionId}/relations/${relationId}`,
    payload,
  )
}

/** 实体合并候选列表 */
export function fetchProjectGraphMergeCandidates(
  projectId: number,
  versionId: number,
): Promise<ProjectGraphMergeCandidate[]> {
  return http.get<ProjectGraphMergeCandidate[]>(
    `/v1/projects/${projectId}/project-graph/versions/${versionId}/merge-candidates`,
  )
}

/** 接受实体合并 */
export function acceptProjectGraphMerge(
  projectId: number,
  versionId: number,
  candidateId: number,
): Promise<ProjectGraphMergeCandidate> {
  return http.post<ProjectGraphMergeCandidate>(
    `/v1/projects/${projectId}/project-graph/versions/${versionId}/merge-candidates/${candidateId}/accept`,
    {},
  )
}

/** 拒绝实体合并 */
export function rejectProjectGraphMerge(
  projectId: number,
  versionId: number,
  candidateId: number,
): Promise<ProjectGraphMergeCandidate> {
  return http.post<ProjectGraphMergeCandidate>(
    `/v1/projects/${projectId}/project-graph/versions/${versionId}/merge-candidates/${candidateId}/reject`,
    {},
  )
}

/** 发布草稿版本 */
export function publishProjectGraphVersion(
  projectId: number,
  versionId: number,
): Promise<ProjectGraphVersion> {
  return http.post<ProjectGraphVersion>(
    `/v1/projects/${projectId}/project-graph/versions/${versionId}/publish`,
    {},
  )
}

/** 恢复历史版本为当前发布版本 */
export function restoreProjectGraphVersion(
  projectId: number,
  versionId: number,
): Promise<ProjectGraphVersion> {
  return http.post<ProjectGraphVersion>(
    `/v1/projects/${projectId}/project-graph/versions/${versionId}/restore`,
    {},
  )
}

/** 版本对比 */
export function compareProjectGraphVersions(
  projectId: number,
  fromVersionId: number,
  toVersionId: number,
): Promise<ProjectGraphVersionCompare> {
  return http.get<ProjectGraphVersionCompare>(
    `/v1/projects/${projectId}/project-graph/versions/compare`,
    { fromVersionId, toVersionId },
  )
}

/** 新增论文更新建议 */
export function fetchProjectGraphUpdateSuggestion(
  projectId: number,
): Promise<ProjectGraphUpdateSuggestion | null> {
  return http.get<ProjectGraphUpdateSuggestion | null>(
    `/v1/projects/${projectId}/project-graph/update-suggestion`,
  )
}

/** 暂不处理更新建议 */
export function dismissProjectGraphUpdateSuggestion(projectId: number): Promise<void> {
  return http.post<void>(`/v1/projects/${projectId}/project-graph/update-suggestion/dismiss`, {})
}
