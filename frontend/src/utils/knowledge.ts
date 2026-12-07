import type { KnowledgeReviewStatus, KnowledgeType } from '@/types/knowledge'

/** 下拉选项，label 为中文文案，value 与后端枚举一致 */
export interface KnowledgeOption<T> {
  label: string
  value: T
}

/** 知识类型中文名，与后端 knowledgeType 枚举一一对应 */
export const KNOWLEDGE_TYPE_LABELS: Record<KnowledgeType, string> = {
  FINDING: '结论发现',
  METHOD: '研究方法',
  DATA: '数据材料',
  CONCEPT: '概念定义',
}

export const KNOWLEDGE_TYPE_OPTIONS: KnowledgeOption<KnowledgeType>[] = [
  { label: '结论发现', value: 'FINDING' },
  { label: '研究方法', value: 'METHOD' },
  { label: '数据材料', value: 'DATA' },
  { label: '概念定义', value: 'CONCEPT' },
]

/** 审核状态中文名 */
export const REVIEW_STATUS_LABELS: Record<KnowledgeReviewStatus, string> = {
  PENDING: '待审核',
  APPROVED: '已通过',
  REJECTED: '已驳回',
}

/** 审核状态色调：待审核橙色、通过绿色、驳回红色 */
export const REVIEW_STATUS_TONES: Record<KnowledgeReviewStatus, 'warning' | 'success' | 'danger'> = {
  PENDING: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
}

export const REVIEW_STATUS_OPTIONS: KnowledgeOption<KnowledgeReviewStatus>[] = [
  { label: '待审核', value: 'PENDING' },
  { label: '已通过', value: 'APPROVED' },
  { label: '已驳回', value: 'REJECTED' },
]

/** 来源类型中文名，未知取值原样展示 */
const SOURCE_TYPE_LABELS: Record<string, string> = {
  MANUAL: '手工录入',
  AI_EXTRACTED: 'AI 抽取',
}

export function knowledgeTypeLabel(type: KnowledgeType): string {
  return KNOWLEDGE_TYPE_LABELS[type] ?? type
}

export function sourceTypeLabel(sourceType: string): string {
  return SOURCE_TYPE_LABELS[sourceType] ?? sourceType
}
