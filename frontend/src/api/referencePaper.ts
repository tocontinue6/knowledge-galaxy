import { http } from '@/request/http'
import type { TaskItem } from '@/types/task'
import type {
  BasicExtractionResponse,
  KnowledgeAssociationSearchResponse,
  ReferenceCitingSearchResponse,
  ReferenceDownloadTask,
  ReferenceExtractionResponse,
  ReferenceIncludeBatchResponse,
  ReferencePaperItem,
  ReferenceReaderContext,
  ReferenceSearchBatchResponse,
  MainlineRelatedNode,
  ResearchRelationAnalysis,
  ResearchRelationJointReading,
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

/** 向后追踪：检索引用核心论文的后续文献（OpenAlex cited_by） */
export function searchCitingPapers(
  projectId: number,
  paperId: number,
): Promise<ReferenceCitingSearchResponse> {
  return http.post<ReferenceCitingSearchResponse>(
    `${basePath(projectId, paperId)}/citing/search`,
    undefined,
    { timeout: SEARCH_TIMEOUT_MS },
  )
}

/** 基于核心论文正式知识节点进行 A/B/C/D 多路关联检索（结果写入候选列表，不直接确认关联） */
export function searchByKnowledgeNodes(
  projectId: number,
  paperId: number,
  nodeIds?: number[],
): Promise<KnowledgeAssociationSearchResponse> {
  return http.post<KnowledgeAssociationSearchResponse>(
    `${basePath(projectId, paperId)}/knowledge-search`,
    nodeIds && nodeIds.length > 0 ? { nodeIds } : {},
    { timeout: SEARCH_TIMEOUT_MS },
  )
}

/** 发起候选论文 AI 精筛（基于知识节点判断 A/B/C/D 关联、评分与推荐等级） */
export function requestCandidateScreening(
  projectId: number,
  paperId: number,
  candidateIds?: number[],
): Promise<TaskItem> {
  const body = candidateIds && candidateIds.length > 0 ? { referenceIds: candidateIds } : undefined
  return http.post<TaskItem>(`${basePath(projectId, paperId)}/screen`, body)
}

/** 确认纳入项目文献：勾选候选后下载/解析、去重并自动触发基础信息提取 */
export function includeReferencePapers(
  projectId: number,
  paperId: number,
  referenceIds: number[],
): Promise<ReferenceIncludeBatchResponse> {
  return http.post<ReferenceIncludeBatchResponse>(
    `${basePath(projectId, paperId)}/include`,
    { referenceIds },
    { timeout: SEARCH_TIMEOUT_MS },
  )
}

/** 查询论文最新基础研究信息提取结果（字段、原文证据、页码与状态） */
export function fetchBasicExtraction(
  projectId: number,
  paperId: number,
): Promise<BasicExtractionResponse> {
  return http.get<BasicExtractionResponse>(
    `/api/v1/projects/${projectId}/papers/${paperId}/basic-extraction`,
  )
}

/** 手动发起或重新发起论文基础研究信息提取 */
export function requestBasicExtraction(
  projectId: number,
  paperId: number,
): Promise<TaskItem> {
  return http.post<TaskItem>(`/api/v1/projects/${projectId}/papers/${paperId}/basic-extraction`)
}

/** 查询核心论文与指定关联论文的最新重要研究关系分析（读取已保存结果，不调用 AI） */
export function fetchResearchRelationPair(
  projectId: number,
  corePaperId: number,
  relatedPaperId: number,
): Promise<ResearchRelationAnalysis> {
  return http.get<ResearchRelationAnalysis>(
    `/api/v1/projects/${projectId}/research-relations/pair`,
    { params: { corePaperId, relatedPaperId } },
  )
}

/** 手动发起或重新分析核心论文与关联论文的研究关系（异步任务） */
export function analyzeResearchRelations(
  projectId: number,
  corePaperId: number,
  relatedPaperIds?: number[],
): Promise<TaskItem[]> {
  return http.post<TaskItem[]>(`/api/v1/projects/${projectId}/research-relations/analyze`, {
    corePaperId,
    relatedPaperIds,
    force: true,
  })
}

/** 确认或驳回一条研究关系 */
export function confirmResearchRelation(
  projectId: number,
  relationId: number,
  confirmed: boolean,
): Promise<ResearchRelationAnalysis> {
  return http.post<ResearchRelationAnalysis>(
    `/api/v1/projects/${projectId}/research-relations/relations/${relationId}/confirm`,
    { confirmed },
  )
}

/** 查询研究主线方法节点的有效关联论文（按节点聚合，含关系与双方证据，不调用 AI） */
export function fetchMainlineRelatedNodes(
  projectId: number,
  corePaperId: number,
): Promise<MainlineRelatedNode[]> {
  return http.get<MainlineRelatedNode[]>(
    `/api/v1/projects/${projectId}/research-relations/by-mainline-node`,
    { params: { corePaperId } },
  )
}

/** 基于已保存研究关系获取联合阅读数据（不调用 AI） */
export function fetchResearchRelationJointReading(
  projectId: number,
  corePaperId: number,
  relatedPaperIds: number[],
  mainlineNodeId?: number,
): Promise<ResearchRelationJointReading> {
  const params: { corePaperId: number; relatedPaperIds?: string; mainlineNodeId?: number } = {
    corePaperId,
  }
  if (relatedPaperIds.length > 0) {
    params.relatedPaperIds = relatedPaperIds.join(',')
  }
  if (mainlineNodeId) {
    params.mainlineNodeId = mainlineNodeId
  }
  return http.get<ResearchRelationJointReading>(
    `/api/v1/projects/${projectId}/research-relations/joint-reading`,
    { params },
  )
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
