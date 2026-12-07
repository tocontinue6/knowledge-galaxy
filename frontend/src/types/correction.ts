/** AI 结果纠错历史，与后端 CorrectionHistoryResponse 一致 */
export interface CorrectionHistoryItem {
  id: number
  before: Record<string, unknown> | null
  after: Record<string, unknown> | null
  note: string | null
  operatorId: number | null
  operatorName: string
  createdAt: string
}

/** 纠错快照字段中文名，覆盖科研空白与知识抽取 */
export const CORRECTION_FIELD_LABELS: Record<string, string> = {
  title: '标题',
  description: '描述',
  gapType: '空白类型',
  rationale: '判断依据',
  feasibility: '可行性',
  potentialValue: '潜在价值',
  confidence: '置信度',
  status: '状态',
  content: '内容',
  knowledgeType: '知识类型',
  researchField: '研究领域',
  tags: '标签',
  reviewStatus: '审核状态',
}
