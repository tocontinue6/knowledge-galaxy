/** 知识类型，与后端 biz_knowledge_item.knowledge_type 取值一致 */
export type KnowledgeType =
  | 'RESEARCH_PROBLEM'
  | 'BACKGROUND'
  | 'CONCEPT'
  | 'METHOD'
  | 'DATASET'
  | 'DATA_PROCESSING'
  | 'EXPERIMENT'
  | 'METRIC'
  | 'FINDING'
  | 'CONTRIBUTION'
  | 'LIMITATION'
  | 'DATA'

/** 审核状态：待审核不参与 AI 检索，通过后进入检索范围 */
export type KnowledgeReviewStatus = 'PENDING' | 'APPROVED' | 'REJECTED'

/** 知识来源证据，pageNumber 为 PDF 物理页序号（1 起），用于跳转原文 */
export interface KnowledgeSource {
  id: number
  paperId: number
  chunkId: number | null
  pageNumber: number | null
  evidenceText: string | null
}

/** 知识条目，字段与后端 KnowledgeResponse 一一对应（列表场景 sources 为空数组） */
export interface KnowledgeItem {
  id: number
  projectId: number
  title: string
  content: string
  knowledgeType: KnowledgeType
  researchField: string | null
  sourceType: string
  reviewStatus: KnowledgeReviewStatus
  confidence: number | null
  tags: string[]
  reviewedBy: number | null
  reviewedAt: string | null
  reviewNote: string | null
  corrected: boolean
  correctedBy: number | null
  correctedAt: string | null
  correctionNote: string | null
  createdAt: string
  updatedAt: string
  sources: KnowledgeSource[]
}

/** 手工录入的来源证据，chunkId 可为空，只标文献与页码 */
export interface KnowledgeSourceInput {
  paperId: number
  chunkId?: number | null
  pageNumber?: number | null
  evidenceText?: string | null
}

/** 知识分页查询参数，pageNum 从 1 开始；空字符串表示不筛选 */
export interface KnowledgeListQuery {
  projectId?: number
  keyword?: string
  knowledgeType?: KnowledgeType | ''
  reviewStatus?: KnowledgeReviewStatus | ''
  pageNum: number
  pageSize: number
}

/** 创建知识请求体，sourceType 固定 MANUAL、reviewStatus 固定 PENDING */
export interface KnowledgeCreatePayload {
  title: string
  content: string
  knowledgeType: KnowledgeType
  researchField?: string | null
  tags: string[]
  sources: KnowledgeSourceInput[]
}

/** 编辑知识请求体，审核状态不在这里修改，必须走 approve/reject */
export interface KnowledgeUpdatePayload {
  title: string
  content: string
  knowledgeType: KnowledgeType
  researchField?: string | null
  tags: string[]
  correctionNote?: string | null
}

/** 审核请求体：通过时 note 可空，驳回时必填 */
export interface KnowledgeReviewPayload {
  note?: string | null
}
