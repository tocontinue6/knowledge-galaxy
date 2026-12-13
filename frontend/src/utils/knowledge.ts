import type { KnowledgeReviewStatus, KnowledgeType } from '@/types/knowledge'

/** 下拉选项，label 为中文文案，value 与后端枚举一致 */
export interface KnowledgeOption<T> {
  label: string
  value: T
}

/** 知识类型中文名，与后端 KnowledgeTypes 注册表一一对应 */
export const KNOWLEDGE_TYPE_LABELS: Record<KnowledgeType, string> = {
  PAPER: '论文',
  RESEARCH_FIELD: '研究领域',
  RESEARCH_TOPIC: '研究主题',
  RESEARCH_PROBLEM: '研究问题',
  QUESTION: '问题',
  BACKGROUND: '研究背景',
  HYPOTHESIS: '研究假设',
  RESEARCH_GOAL: '研究目标',
  CONTRIBUTION: '创新贡献',
  CONCEPT: '概念理论',
  THEORY: '理论',
  FORMULA: '公式',
  METHOD: '研究方法',
  ALGORITHM: '算法',
  MODEL: '模型',
  NETWORK_STRUCTURE: '网络结构',
  TECH_MODULE: '技术模块',
  OPTIMIZATION_STRATEGY: '优化策略',
  LOSS_FUNCTION: '损失函数',
  TRAINING_METHOD: '训练方法',
  FEATURE_EXTRACTION: '特征提取',
  DATASET: '数据集',
  DATA: '数据（历史）',
  DATA_SOURCE: '数据来源',
  DATA_COLLECTION: '数据采集',
  DATA_PROCESSING: '数据处理',
  DATA_SPLIT: '数据划分',
  EXPERIMENT: '实验设计',
  EXPERIMENT_CONFIG: '实验配置',
  EXPERIMENT_MODEL: '实验模型',
  EXPERIMENT_RESULT: '实验结果',
  METRIC: '评价指标',
  FINDING: '研究发现',
  RESEARCH_CONCLUSION: '研究结论',
  LIMITATION: '研究局限',
  FUTURE_DIRECTION: '未来研究方向',
  NOTE: '笔记',
}

export const KNOWLEDGE_TYPE_OPTIONS: KnowledgeOption<KnowledgeType>[] = [
  { label: '研究背景', value: 'BACKGROUND' },
  { label: '研究问题', value: 'RESEARCH_PROBLEM' },
  { label: '概念理论', value: 'CONCEPT' },
  { label: '研究方法', value: 'METHOD' },
  { label: '数据集', value: 'DATASET' },
  { label: '数据处理', value: 'DATA_PROCESSING' },
  { label: '实验设计', value: 'EXPERIMENT' },
  { label: '评价指标', value: 'METRIC' },
  { label: '研究发现', value: 'FINDING' },
  { label: '创新贡献', value: 'CONTRIBUTION' },
  { label: '研究局限', value: 'LIMITATION' },
  { label: '数据（历史）', value: 'DATA' },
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
