/** 引用文献匹配状态，与后端 biz_reference_paper.match_status 一致 */
export type ReferenceMatchStatus = 'UNMATCHED' | 'CANDIDATE' | 'MATCHED' | 'FAILED'

/** 匹配置信度 / AI 推荐置信度 */
export type ReferenceConfidence = 'HIGH' | 'MEDIUM' | 'LOW'

/** AI 重要程度等级 */
export type ReferenceImportanceLevel = 'CORE' | 'IMPORTANT' | 'NORMAL'

/** 引用文献条目，字段与后端 ReferencePaperResponse 一一对应（id 均为数字） */
export interface ReferenceReaderContext {
  referenceId: number
  corePaperId: number
  referenceIndex: number
  title: string | null
  abstractText: string | null
  citationContexts: string[]
}

export interface ReferencePaperItem {
  id: number
  projectId: number
  corePaperId: number
  referenceIndex: number
  teiId: string | null
  title: string | null
  authors: string[]
  year: number | null
  doi: string | null
  journal: string | null
  oaStatus: string | null
  oaUrl: string | null
  landingPageUrl: string | null
  openalexId: string | null
  semanticScholarId: string | null
  abstractText: string | null
  referenceText: string | null
  citationContexts: string[]
  matchStatus: ReferenceMatchStatus
  matchSource: string | null
  matchConfidence: ReferenceConfidence | null
  importanceLevel: ReferenceImportanceLevel | null
  importanceScore: number | null
  citationType: string | null
  recommendationReason: string | null
  recommendationConfidence: ReferenceConfidence | null
  downloadStatus: string
  fileId: number | null
  filePath: string | null
  fileSource: string | null
  versionType: string | null
  failureReason: string | null
}

/** GROBID 提取响应 */
export interface ReferenceExtractionResponse {
  projectId: number
  corePaperId: number
  headerTitle: string | null
  headerAuthors: string[]
  headerYear: number | null
  headerDoi: string | null
  referenceCount: number
  references: ReferencePaperItem[]
}

/** 单条学术检索结果摘要 */
export interface ReferenceSearchItem {
  referenceId: number
  referenceIndex: number | null
  status: 'FOUND' | 'NO_MATCH' | 'ERROR'
  matchStatus: ReferenceMatchStatus
  matchConfidence: ReferenceConfidence | null
  matchSource: string | null
  title: string | null
  doi: string | null
  year: number | null
  journal: string | null
  abstractAvailable: boolean
  oaStatus: string | null
  oaUrl: string | null
  landingPageUrl: string | null
  openalexId: string | null
  semanticScholarId: string | null
  message: string | null
}

/** 批量学术检索响应 */
export interface ReferenceSearchBatchResponse {
  projectId: number
  corePaperId: number
  total: number
  foundCount: number
  noMatchCount: number
  errorCount: number
  items: ReferenceSearchItem[]
}

/** 批量下载任务状态 */
export type ReferenceDownloadTaskStatus = 'PENDING' | 'RUNNING' | 'COMPLETED' | 'FAILED'

/** 批量下载任务明细，status 与引用文献下载状态一致 */
export interface ReferenceDownloadTaskItem {
  id: number
  taskId: number
  referencePaperId: number
  referenceIndex: number | null
  title: string | null
  status: string
  retryCount: number
  sourceUrl: string | null
  failureReason: string | null
  startedAt: string | null
  completedAt: string | null
}

/** 批量下载任务（前端轮询与失败重试使用） */
export interface ReferenceDownloadTask {
  id: number
  projectId: number
  corePaperId: number
  totalCount: number
  successCount: number
  failedCount: number
  pendingCount: number
  progress: number
  taskStatus: ReferenceDownloadTaskStatus
  errorMessage: string | null
  createdAt: string | null
  startedAt: string | null
  completedAt: string | null
  items: ReferenceDownloadTaskItem[]
}
