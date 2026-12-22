import { http } from '@/request/http'
import type { TaskItem } from '@/types/task'
import type {
  ReferenceDownloadTask,
  ReferenceExtractionResponse,
  ReferencePaperItem,
  ReferenceReaderContext,
  ReferenceSearchBatchResponse,
} from '@/types/referencePaper'

const EXTRACT_TIMEOUT_MS = 180000
const SEARCH_TIMEOUT_MS = 300000

function basePath(projectId: number, paperId: number): string {
  return `/v1/projects/${projectId}/papers/${paperId}/reference-papers`
}

/** 阅读引用论文时获取来自核心论文的引用上下文与摘要 */
export function fetchReferenceReaderContext(
  projectId: number,
  paperId: number,
): Promise<ReferenceReaderContext | null> {
  return http.get<ReferenceReaderContext | null>(
    `/v1/projects/${projectId}/reference-reader-context?paperId=${paperId}`,
  )
}

/** 已提取的引用文献列表 */
export function fetchReferencePapers(
  projectId: number,
  paperId: number,
): Promise<ReferencePaperItem[]> {
  return http.get<ReferencePaperItem[]>(basePath(projectId, paperId))
}

/** 调用 GROBID 提取核心论文的直接参考文献并入库（同步执行，耗时取决于论文长度） */
export function extractReferencePapers(
  projectId: number,
  paperId: number,
): Promise<ReferenceExtractionResponse> {
  return http.post<ReferenceExtractionResponse>(`${basePath(projectId, paperId)}/extract`, undefined, {
    timeout: EXTRACT_TIMEOUT_MS,
  })
}

/** 批量学术检索与匹配定级；referenceIds 为空表示处理全部有效引用文献 */
export function searchReferencePapers(
  projectId: number,
  paperId: number,
  referenceIds?: number[],
): Promise<ReferenceSearchBatchResponse> {
  const body = referenceIds && referenceIds.length > 0 ? { referenceIds } : undefined
  return http.post<ReferenceSearchBatchResponse>(`${basePath(projectId, paperId)}/search`, body, {
    timeout: SEARCH_TIMEOUT_MS,
  })
}

/** 发起引用文献匹配定级与 AI 重要程度分析异步任务 */
export function requestReferenceAnalysis(
  projectId: number,
  paperId: number,
  referenceIds?: number[],
): Promise<TaskItem> {
  const body = referenceIds && referenceIds.length > 0 ? { referenceIds } : undefined
  return http.post<TaskItem>(`${basePath(projectId, paperId)}/analyze`, body)
}

/** 发起引用论文后台批量下载任务 */
export function startReferenceDownloadBatch(
  projectId: number,
  paperId: number,
  referenceIds: number[],
): Promise<ReferenceDownloadTask> {
  return http.post<ReferenceDownloadTask>(`${basePath(projectId, paperId)}/download-batch`, {
    referenceIds,
  })
}

/** 查询当前核心论文进行中的批量下载任务 */
export function fetchActiveReferenceDownloadTask(
  projectId: number,
  paperId: number,
): Promise<ReferenceDownloadTask | null> {
  return http.get<ReferenceDownloadTask | null>(
    `${basePath(projectId, paperId)}/download-batch/active`,
  )
}

/** 查询批量下载任务进度与明细（前端轮询） */
export function fetchReferenceDownloadTask(
  projectId: number,
  paperId: number,
  taskId: number,
): Promise<ReferenceDownloadTask> {
  return http.get<ReferenceDownloadTask>(
    `${basePath(projectId, paperId)}/download-batch/${taskId}`,
  )
}

/** 重试批量下载任务中的失败条目 */
export function retryReferenceDownloadItem(
  projectId: number,
  paperId: number,
  taskId: number,
  itemId: number,
): Promise<ReferenceDownloadTask> {
  return http.post<ReferenceDownloadTask>(
    `${basePath(projectId, paperId)}/download-batch/${taskId}/items/${itemId}/retry`,
  )
}

/** 尝试升级已获取引用论文的来源版本（仅接受更高优先级版本，不降低当前版本） */
export function upgradeReferencePaperVersion(
  projectId: number,
  paperId: number,
  referenceId: number,
): Promise<ReferencePaperItem> {
  return http.post<ReferencePaperItem>(
    `${basePath(projectId, paperId)}/${referenceId}/version/upgrade`,
  )
}
