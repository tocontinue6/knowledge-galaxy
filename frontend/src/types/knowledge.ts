/** 知识实体类型，与后端 KnowledgeTypes 注册表取值一致 */
export type KnowledgeType =
  | 'PAPER'
  | 'RESEARCH_FIELD'
  | 'RESEARCH_TOPIC'
  | 'RESEARCH_PROBLEM'
  | 'QUESTION'
  | 'BACKGROUND'
  | 'HYPOTHESIS'
  | 'RESEARCH_GOAL'
  | 'CONTRIBUTION'
  | 'CONCEPT'
  | 'THEORY'
  | 'FORMULA'
  | 'METHOD'
  | 'ALGORITHM'
  | 'MODEL'
  | 'NETWORK_STRUCTURE'
  | 'TECH_MODULE'
  | 'OPTIMIZATION_STRATEGY'
  | 'LOSS_FUNCTION'
  | 'TRAINING_METHOD'
  | 'FEATURE_EXTRACTION'
  | 'DATASET'
  | 'DATA'
  | 'DATA_SOURCE'
  | 'DATA_COLLECTION'
  | 'DATA_PROCESSING'
  | 'DATA_SPLIT'
  | 'EXPERIMENT'
  | 'EXPERIMENT_CONFIG'
  | 'EXPERIMENT_MODEL'
  | 'EXPERIMENT_RESULT'
  | 'METRIC'
  | 'FINDING'
  | 'RESEARCH_CONCLUSION'
  | 'LIMITATION'
  | 'FUTURE_DIRECTION'
  | 'NOTE'

/** 审核状态：待审核不参与 AI 检索，通过后进入检索范围 */
export type KnowledgeReviewStatus = 'PENDING' | 'APPROVED' | 'REJECTED'

/** 论文提及 / 原文证据：relationId 非空表示该证据支撑一条知识关系 */
export interface KnowledgeSource {
  id: number
  knowledgeId?: number | null
  relationId?: number | null
  paperId: number
  chunkId: number | null
  pageNumber: number | null
  section?: string | null
  mentionType?: string | null
  evidenceType?: string | null
  evidenceText: string | null
  confidence?: number | null
  reviewStatus?: string | null
}

/** 去重状态：UNIQUE 独立，POSSIBLE_DUP 疑似重复，CONFIRMED_DUP 确认重复，MERGED 已人工合并 */
export type KnowledgeDedupStatus = 'UNIQUE' | 'POSSIBLE_DUP' | 'CONFIRMED_DUP' | 'MERGED'

/** 知识条目，字段与后端 KnowledgeResponse 一一对应（列表场景 sources 为空数组） */
export interface KnowledgeItem {
  id: number
  projectId: number
  title: string
  /** 别名或标准名称 */
  alias?: string | null
  content: string
  knowledgeType: KnowledgeType
  researchField: string | null
  sourceType: string
  reviewStatus: KnowledgeReviewStatus
  confidence: number | null
  tags: string[]
  dedupStatus?: KnowledgeDedupStatus | null
  duplicateOfId?: number | null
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
  /** 来源论文标题（列表场景由后端按首条来源证据补全），无来源时为 null */
  sourcePaperTitle?: string | null
}

/** 手工录入的来源证据，chunkId 可为空，只标文献与页码 */
export interface KnowledgeSourceInput {
  paperId: number
  chunkId?: number | null
  pageNumber?: number | null
  section?: string | null
  mentionType?: string | null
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
  alias?: string | null
  content: string
  knowledgeType: KnowledgeType
  researchField?: string | null
  tags: string[]
  sources: KnowledgeSourceInput[]
}

/** 编辑知识请求体，审核状态不在这里修改，必须走 approve/reject */
export interface KnowledgeUpdatePayload {
  title: string
  alias?: string | null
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

/** 批量审核动作 */
export type BatchReviewAction = 'APPROVE' | 'REJECT'

/** 批量审核结果：reviewed 实际处理数，skipped 非待审核或不属于项目的跳过数 */
export interface BatchReviewResult {
  reviewed: number
  skipped: number
}

/** 重复知识候选：canonicalTitle 指向项目内主节点 */
export interface KnowledgeDuplicateItem {
  id: number
  title: string
  knowledgeType: KnowledgeType
  content: string
  dedupStatus: KnowledgeDedupStatus
  duplicateOfId: number | null
  canonicalTitle: string | null
  sourceCount: number
  confidence: number | null
  createdAt: string
}
