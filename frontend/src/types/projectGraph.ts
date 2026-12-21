/** 项目知识库统计与旧项目图谱状态（仅保留知识库概览所需字段） */

export type ProjectGraphStatus = 'NOT_CREATED' | 'BUILDING' | 'DRAFT' | 'PUBLISHED' | 'FAILED'

export interface KnowledgeBaseOverview {
  paperTotal: number
  parsedCount: number
  extractedCount: number
  extractingCount: number
  knowledgeCount: number
  approvedCount: number
  pendingCount: number
  formalGraphPaperCount: number
  knowledgeStatus: 'EMPTY' | 'COLLECTING' | 'PROCESSING' | 'READY'
  graph: {
    graphId: number
    name: string
    status: ProjectGraphStatus
    publishedVersionId: number | null
    publishedVersionNo: number | null
    publishedAt: string | null
    draftVersionId: number | null
    draftVersionNo: number | null
    updateStatus: 'NO_UPDATE' | 'UPDATE_AVAILABLE'
    newPaperCount: number
  } | null
}
