/** 引用文献匹配状态，与后端 biz_reference_paper.match_status 一致 */
export type ReferenceMatchStatus = 'UNMATCHED' | 'CANDIDATE' | 'MATCHED' | 'FAILED'

/** 匹配置信度 / AI 推荐置信度 */
export type ReferenceConfidence = 'HIGH' | 'MEDIUM' | 'LOW'

/** AI 重要程度等级 */
export type ReferenceImportanceLevel = 'CORE' | 'IMPORTANT' | 'NORMAL'

/** 候选来源方向：向前追溯参考文献 / 向后追踪被引文献 / 手动导入 / 知识节点检索 */
export type ReferenceSourceType = 'REFERENCE' | 'CITING' | 'MANUAL' | 'KNOWLEDGE'

/** AI 精筛相关性类型（旧版兼容字段） */
export type ReferenceRelevanceType = 'CONTENT' | 'METHOD' | 'BOTH' | 'GENERAL'

/** 跨论文知识节点关联类型：A 相同实体 / B 同体系成员 / C 版本变体 / D 同问题其他路线 */
export type ReferenceConnectionType = 'A' | 'B' | 'C' | 'D' | 'NONE'

/** 推荐等级：HIGH 高度相关 / MEDIUM 明确知识关联 / SUPPLEMENT 补充 / NOT_RECOMMENDED 不推荐 */
export type ReferenceRecommendationLevel = 'HIGH' | 'MEDIUM' | 'SUPPLEMENT' | 'NOT_RECOMMENDED'

/** 证据完整程度 */
export type ReferenceEvidenceCompleteness = 'FULL_TEXT' | 'ABSTRACT_ONLY' | 'TITLE_ONLY' | 'NONE'

/** 关联验证状态 */
export type ReferenceVerificationStatus = 'CONFIRMED' | 'PENDING_VERIFY' | 'NOT_VERIFIED'

/** 确认纳入状态 */
export type ReferenceIncludedStatus = 'NOT_INCLUDED' | 'INCLUDED'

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
  sourceType: ReferenceSourceType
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
  contentRelevance: number | null
  methodRelevance: number | null
  relevanceType: ReferenceRelevanceType | null
  yearPriority: string | null
  citationType: string | null
  recommendationReason: string | null
  recommendationConfidence: ReferenceConfidence | null
  screeningReason: string | null
  screeningConfidence: ReferenceConfidence | null
  downloadStatus: string
  fileId: number | null
  filePath: string | null
  fileSource: string | null
  versionType: string | null
  failureReason: string | null
  includedStatus: ReferenceIncludedStatus
  includedPaperId: number | null
  includedAt: string | null
  basicExtractionStatus: string | null
  basicExtractionError: string | null
  basicExtractionId: number | null
  connectionType: ReferenceConnectionType | null
  associationScore: number | null
  recommendationLevel: ReferenceRecommendationLevel | null
  matchedKnowledgeNodeId: number | null
  matchedKnowledgeNodeTitle: string | null
  matchedKnowledgeNodeType: string | null
  associationReason: string | null
  coreEvidence: string | null
  candidateEvidence: string | null
  evidenceCompleteness: ReferenceEvidenceCompleteness | null
  verificationStatus: ReferenceVerificationStatus | null
  associationUpdatedAt: string | null
}

/** 基础研究信息提取单项 */
export interface BasicExtractionItem {
  fieldKey: string
  fieldLabel: string
  content: string | null
  evidenceText: string | null
  pageNumber: number | null
  sourceKind: 'AUTHOR_STATEMENT' | 'MODEL_INFERENCE' | 'NONE' | string
  extractionStatus: 'EXTRACTED' | 'MISSING' | 'UNCONFIRMED' | string
  reason: string | null
}

/** 基础研究信息提取结果 */
export interface BasicExtractionResponse {
  id: number | null
  projectId: number
  paperId: number
  status: 'NOT_STARTED' | 'COMPLETED' | 'PARTIAL' | 'FAILED' | string
  abstractMissing: boolean
  errorMessage: string | null
  modelName: string | null
  extractionVersion: number | null
  extractedAt: string | null
  items: BasicExtractionItem[]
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

/** 向后追踪业务状态（HTTP 200 不代表业务成功） */
export type CitingSearchStatus =
  | 'SUCCESS'
  | 'OPENALEX_RATE_LIMIT'
  | 'OPENALEX_NOT_FOUND'
  | 'OPENALEX_NETWORK_ERROR'
  | 'OPENALEX_SERVER_ERROR'
  | 'OPENALEX_METADATA_INSUFFICIENT'
  | 'OPENALEX_MATCH_AMBIGUOUS'
  | 'OPENALEX_UNKNOWN_ERROR'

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

/** 向后追踪结果摘要 */
export interface KnowledgeAnchorSummary {
  nodeId: number
  title: string
  knowledgeType: string | null
  englishName: string | null
  aliases: string[]
  priority: number
}

export interface KnowledgeAssociationSearchResponse {
  projectId: number
  corePaperId: number
  anchorsUsed: KnowledgeAnchorSummary[]
  queryCount: number
  fetchedCount: number
  createdCount: number
  updatedCount: number
  skippedCount: number
  warnings: string[]
  message: string | null
}

export interface ReferenceCitingSearchResponse {
  projectId: number
  corePaperId: number
  totalFetched: number
  createdCount: number
  updatedCount: number
  skippedCount: number
  /** 兼容尚未升级的旧后端：字段缺失时按 message 是否为空的旧逻辑处理 */
  status?: CitingSearchStatus
  message: string | null
}

/** 单个候选确认纳入结果 */
export interface ReferenceIncludeItem {
  referenceId: number
  title: string | null
  status: 'INCLUDED' | 'ALREADY_INCLUDED' | 'DUPLICATE_REUSED' | 'DOWNLOADING' | 'DOWNLOAD_FAILED' | 'FAILED'
  paperId: number | null
  fileId: number | null
  downloadStatus: string | null
  message: string | null
}

/** 批量确认纳入响应 */
export interface ReferenceIncludeBatchResponse {
  projectId: number
  corePaperId: number
  total: number
  includedCount: number
  reusedCount: number
  pendingCount: number
  failedCount: number
  items: ReferenceIncludeItem[]
}

/** 单条重要研究关系 */
export interface ResearchRelationItem {
  id: number
  coreMainlineNodeId: number | null
  relationType: string
  relationLabel: string
  coreObject: string | null
  relatedObject: string | null
  explanation: string | null
  coreEvidence: string | null
  corePage: number | null
  relatedEvidence: string | null
  relatedPage: number | null
  confidence: 'HIGH' | 'MEDIUM' | 'LOW' | string
  evidenceStatus: 'SUPPORTED' | 'INSUFFICIENT' | string
  confirmStatus: 'PENDING' | 'CONFIRMED' | 'REJECTED' | string
  confirmedBy: number | null
  confirmedAt: string | null
}

/** 核心论文与某篇关联论文的最新研究关系分析 */
export interface ResearchRelationAnalysis {
  id: number | null
  projectId: number
  corePaperId: number
  relatedPaperId: number
  corePaperTitle: string | null
  relatedPaperTitle: string | null
  relationVersion: number | null
  status: 'NOT_ANALYZED' | 'RELATION_FOUND' | 'NO_RELATION' | 'UNCERTAIN' | 'FAILED' | string
  summary: string | null
  errorMessage: string | null
  stale: boolean
  staleReason: string | null
  staleAt: string | null
  coreMainlineId: number | null
  coreMainlineVersion: number | null
  coreBasicExtractionId: number | null
  relatedBasicExtractionId: number | null
  modelName: string | null
  analyzedAt: string | null
  relations: ResearchRelationItem[]
}

/** 研究关系联合阅读：单篇论文的原文证据定位项 */
export interface ResearchRelationJointEvidence {
  evidenceId: number | null
  nodeId: number | null
  nodeTitle: string | null
  nodeKnowledgeType: string | null
  matchType: string | null
  matchTypeLabel: string | null
  evidenceNature: string
  sourceKind: string
  chunkId: number | null
  pageNumber: number | null
  section: string | null
  evidenceText: string | null
  reasoning: string | null
  needsConfirmation: boolean
}

/** 研究关系联合阅读：单篇论文及其证据 */
export interface ResearchRelationJointPaper {
  paperId: number
  title: string
  fileId: number | null
  fileType: string | null
  pageCount: number | null
  role: 'CORE' | 'RELATED' | string
  evidences: ResearchRelationJointEvidence[]
}

/** 研究关系联合阅读：已保存的单条研究关系 */
export interface ResearchRelationJointRelation extends ResearchRelationItem {
  relatedPaperId: number
  mainlineNodeTitle: string | null
}

/** 研究关系联合阅读响应（只读取已保存研究关系，不调用 AI） */
export interface ResearchRelationJointReading {
  projectId: number
  corePaperId: number
  corePaperTitle: string
  mainlineId: number | null
  mainlineNodeId: number | null
  mainlineNodeTitle: string | null
  papers: ResearchRelationJointPaper[]
  relations: ResearchRelationJointRelation[]
}

/** 研究主线方法节点下的一篇关联论文（含该节点相关的关系与双方证据） */
export interface MainlineRelatedPaperItem {
  relatedPaperId: number
  relatedPaperTitle: string | null
  relatedPaperYear: number | null
  primaryRelationType: string | null
  primaryRelationLabel: string | null
  relationSummary: string | null
  maxConfidence: string | null
  hasPendingConfirm: boolean
  relationCount: number
  relations: ResearchRelationItem[]
}

/** 研究主线方法节点关联入口 */
export interface MainlineRelatedNode {
  mainlineId: number
  nodeId: number
  nodeTitle: string
  stage: string
  papers: MainlineRelatedPaperItem[]
}


