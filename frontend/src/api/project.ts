import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type {
  Project,
  ProjectCreatePayload,
  ProjectListQuery,
  ProjectOverview,
  ProjectUpdatePayload,
} from '@/types/project'

/** 分页查询项目：status、keyword 为空时不传，保证与后端契约一致 */
export function fetchProjects(query: ProjectListQuery): Promise<PageResult<Project>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  if (query.status) {
    params.status = query.status
  }
  const keyword = query.keyword?.trim()
  if (keyword) {
    params.keyword = keyword
  }
  return http.get<PageResult<Project>>('/v1/projects', params)
}

/** 创建项目 */
export function createProject(payload: ProjectCreatePayload): Promise<Project> {
  return http.post<Project>('/v1/projects', payload)
}

/** 项目详情 */
export function fetchProject(projectId: number): Promise<Project> {
  return http.get<Project>(`/v1/projects/${projectId}`)
}

/** 更新项目（含归档），必须回传 version */
export function updateProject(projectId: number, payload: ProjectUpdatePayload): Promise<Project> {
  return http.put<Project>(`/v1/projects/${projectId}`, payload)
}

/** 设置/清除项目默认模型：modelProfileId 为空表示清除 */
export function updateProjectDefaultModel(
  projectId: number,
  modelProfileId: number | null,
): Promise<Project> {
  return http.put<Project>(`/v1/projects/${projectId}/default-model`, { modelProfileId })
}

/** 删除项目：后端级联软删除，返回 data 为 null */
export function removeProject(projectId: number): Promise<null> {
  return http.delete<null>(`/v1/projects/${projectId}`)
}

/** 项目概览统计 */
export function fetchProjectOverview(projectId: number): Promise<ProjectOverview> {
  return http.get<ProjectOverview>(`/v1/projects/${projectId}/overview`)
}
