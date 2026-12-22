import { http } from '@/request/http'
import type { KnowledgeBaseOverview } from '@/types/projectGraph'

/** 项目知识库积累统计与状态 */
export function fetchKnowledgeBaseOverview(projectId: number): Promise<KnowledgeBaseOverview> {
  return http.get<KnowledgeBaseOverview>(`/v1/projects/${projectId}/knowledge-base/overview`)
}
