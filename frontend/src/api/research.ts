import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type {
  ResearchAchievement,
  ResearchAchievementPayload,
  ResearchDataset,
  ResearchDatasetPayload,
  ResearchExperiment,
  ResearchExperimentPayload,
  ResearchIdea,
  ResearchIdeaPayload,
  ResearchListQuery,
  ResearchModel,
  ResearchModelPayload,
} from '@/types/research'

/** 把查询条件转换为请求参数，空关键字不传，保持与后端可选参数一致 */
function toListParams(query: ResearchListQuery): Record<string, unknown> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  const keyword = query.keyword?.trim()
  if (keyword) {
    params.keyword = keyword
  }
  return params
}

// ---------------------------------------------------------------------------
// 科研想法
// ---------------------------------------------------------------------------

export function fetchResearchIdeas(
  projectId: number,
  query: ResearchListQuery,
): Promise<PageResult<ResearchIdea>> {
  return http.get<PageResult<ResearchIdea>>(`/v1/projects/${projectId}/ideas`, toListParams(query))
}

export function createResearchIdea(
  projectId: number,
  payload: ResearchIdeaPayload,
): Promise<ResearchIdea> {
  return http.post<ResearchIdea>(`/v1/projects/${projectId}/ideas`, payload)
}

export function fetchResearchIdea(ideaId: number): Promise<ResearchIdea> {
  return http.get<ResearchIdea>(`/v1/ideas/${ideaId}`)
}

export function updateResearchIdea(
  ideaId: number,
  payload: ResearchIdeaPayload,
): Promise<ResearchIdea> {
  return http.put<ResearchIdea>(`/v1/ideas/${ideaId}`, payload)
}

export function deleteResearchIdea(ideaId: number): Promise<null> {
  return http.delete<null>(`/v1/ideas/${ideaId}`)
}

// ---------------------------------------------------------------------------
// 数据集
// ---------------------------------------------------------------------------

export function fetchResearchDatasets(
  projectId: number,
  query: ResearchListQuery,
): Promise<PageResult<ResearchDataset>> {
  return http.get<PageResult<ResearchDataset>>(
    `/v1/projects/${projectId}/datasets`,
    toListParams(query),
  )
}

export function createResearchDataset(
  projectId: number,
  payload: ResearchDatasetPayload,
): Promise<ResearchDataset> {
  return http.post<ResearchDataset>(`/v1/projects/${projectId}/datasets`, payload)
}

export function fetchResearchDataset(datasetId: number): Promise<ResearchDataset> {
  return http.get<ResearchDataset>(`/v1/datasets/${datasetId}`)
}

export function updateResearchDataset(
  datasetId: number,
  payload: ResearchDatasetPayload,
): Promise<ResearchDataset> {
  return http.put<ResearchDataset>(`/v1/datasets/${datasetId}`, payload)
}

export function deleteResearchDataset(datasetId: number): Promise<null> {
  return http.delete<null>(`/v1/datasets/${datasetId}`)
}

// ---------------------------------------------------------------------------
// 模型与算法
// ---------------------------------------------------------------------------

export function fetchResearchModels(
  projectId: number,
  query: ResearchListQuery,
): Promise<PageResult<ResearchModel>> {
  return http.get<PageResult<ResearchModel>>(
    `/v1/projects/${projectId}/models`,
    toListParams(query),
  )
}

export function createResearchModel(
  projectId: number,
  payload: ResearchModelPayload,
): Promise<ResearchModel> {
  return http.post<ResearchModel>(`/v1/projects/${projectId}/models`, payload)
}

export function fetchResearchModel(modelId: number): Promise<ResearchModel> {
  return http.get<ResearchModel>(`/v1/models/${modelId}`)
}

export function updateResearchModel(
  modelId: number,
  payload: ResearchModelPayload,
): Promise<ResearchModel> {
  return http.put<ResearchModel>(`/v1/models/${modelId}`, payload)
}

export function deleteResearchModel(modelId: number): Promise<null> {
  return http.delete<null>(`/v1/models/${modelId}`)
}

// ---------------------------------------------------------------------------
// 实验记录
// ---------------------------------------------------------------------------

export function fetchResearchExperiments(
  projectId: number,
  query: ResearchListQuery,
): Promise<PageResult<ResearchExperiment>> {
  return http.get<PageResult<ResearchExperiment>>(
    `/v1/projects/${projectId}/experiments`,
    toListParams(query),
  )
}

export function createResearchExperiment(
  projectId: number,
  payload: ResearchExperimentPayload,
): Promise<ResearchExperiment> {
  return http.post<ResearchExperiment>(`/v1/projects/${projectId}/experiments`, payload)
}

export function fetchResearchExperiment(experimentId: number): Promise<ResearchExperiment> {
  return http.get<ResearchExperiment>(`/v1/experiments/${experimentId}`)
}

export function updateResearchExperiment(
  experimentId: number,
  payload: ResearchExperimentPayload,
): Promise<ResearchExperiment> {
  return http.put<ResearchExperiment>(`/v1/experiments/${experimentId}`, payload)
}

export function deleteResearchExperiment(experimentId: number): Promise<null> {
  return http.delete<null>(`/v1/experiments/${experimentId}`)
}

// ---------------------------------------------------------------------------
// 科研成果
// ---------------------------------------------------------------------------

export function fetchResearchAchievements(
  projectId: number,
  query: ResearchListQuery,
): Promise<PageResult<ResearchAchievement>> {
  return http.get<PageResult<ResearchAchievement>>(
    `/v1/projects/${projectId}/achievements`,
    toListParams(query),
  )
}

export function createResearchAchievement(
  projectId: number,
  payload: ResearchAchievementPayload,
): Promise<ResearchAchievement> {
  return http.post<ResearchAchievement>(`/v1/projects/${projectId}/achievements`, payload)
}

export function fetchResearchAchievement(achievementId: number): Promise<ResearchAchievement> {
  return http.get<ResearchAchievement>(`/v1/achievements/${achievementId}`)
}

export function updateResearchAchievement(
  achievementId: number,
  payload: ResearchAchievementPayload,
): Promise<ResearchAchievement> {
  return http.put<ResearchAchievement>(`/v1/achievements/${achievementId}`, payload)
}

export function deleteResearchAchievement(achievementId: number): Promise<null> {
  return http.delete<null>(`/v1/achievements/${achievementId}`)
}
