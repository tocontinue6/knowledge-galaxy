import { http } from '@/request/http'

/** 学习路径步骤 */
export interface LearningPathStep {
  knowledgeId: number
  title: string
  reason: string | null
  action: string | null
}

/** 学习路径生成结果 */
export interface LearningPathResult {
  reportId: number
  goal: string
  steps: LearningPathStep[]
  suggestion: string | null
  modelName: string | null
}

/** 基于项目知识图谱生成学习路径（同时归档为报告） */
export function generateLearningPath(projectId: number): Promise<LearningPathResult> {
  return http.post<LearningPathResult>(`/v1/projects/${projectId}/learning-paths`)
}
