import { http } from '@/request/http'
import type { RetrievalPreview } from '@/types/retrieval'
import type { TaskItem } from '@/types/task'

/** 检索预览：双路召回 + 重排 + 上下文构建，仅用于调试面板 */
export function previewRetrieval(
  projectId: number,
  query: string,
  topK: number,
): Promise<RetrievalPreview> {
  return http.get<RetrievalPreview>(`/v1/projects/${projectId}/retrieval/preview`, {
    query,
    topK,
  })
}

/** 生成或重建向量：paperId 为空表示整个项目，返回异步任务 */
export function requestEmbedding(projectId: number, paperId?: number | null): Promise<TaskItem> {
  return http.post<TaskItem>(
    `/v1/projects/${projectId}/retrieval/embed`,
    paperId ? { paperId } : {},
  )
}
