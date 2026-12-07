/** 检索命中类型：文献分块或已审核知识 */
export type RetrievalItemType = 'CHUNK' | 'KNOWLEDGE'

/** 检索模式：双路召回 / 仅关键词（无可用向量时降级） */
export type RetrievalMode = 'HYBRID' | 'KEYWORD_ONLY'

/** 单条命中，字段与后端 RetrievalItem 一一对应 */
export interface RetrievalItem {
  type: RetrievalItemType
  paperId: number | null
  chunkId: number | null
  knowledgeId: number | null
  pageNumber: number | null
  sectionTitle: string | null
  knowledgeType: string | null
  title: string | null
  text: string
  vectorScore: number
  keywordScore: number
  score: number
}

/** 检索预览结果，context 为按 token 预算裁剪后的上下文 */
export interface RetrievalPreview {
  query: string
  mode: RetrievalMode
  degraded: boolean
  vectorReady: boolean
  topK: number
  elapsedMs: number
  items: RetrievalItem[]
  context: string
}
