/**
 * 多图谱视图注册表：统一维护五种视图的标识、定位、关注的知识类型、
 * 关系语义与统计项。视图只定义筛选与展示规则，不复制实体数据。
 *
 * 第一步只接入「综合探索」的真实数据；其余四个专业视图先提供
 * 页面框架与明确空状态，节点、关系与统计将在后续步骤接入。
 */

import type { GraphNode, GraphViewKey, KnowledgeRelationType } from '@/types/graph'

export type { GraphViewKey }

/** 统计项占位：key 与后续接口字段对应，label 用于展示 */
export interface GraphViewStatSlot {
  key: string
  label: string
}

export interface GraphViewDefinition {
  key: GraphViewKey
  label: string
  /** 视图定位说明，用于页头与侧栏 */
  description: string
  /** 可视形态，例如「关系网络」「流程图」 */
  visualForm: string
  /** 该视图关注的知识类型（说明用途，不代表已有数据） */
  nodeTypes: string[]
  /** 该视图关注的关系语义（说明用途，不代表已有数据） */
  relationTypes: string[]
  /** 统计项占位，数值来自数据库真实统计 */
  stats: GraphViewStatSlot[]
  /** 是否已接入真实图谱数据 */
  dataReady: boolean
}

export const GRAPH_VIEWS: GraphViewDefinition[] = [
  {
    key: 'overview',
    label: '综合探索',
    description:
      '查看项目中已发布的跨主题知识网络：以已审核知识为节点、以关系为边，AI 推荐关系需审核后进入正式图谱。',
    visualForm: '关系网络',
    nodeTypes: [
      '论文',
      '研究主题',
      '研究问题',
      '背景与理论',
      '方法与技术',
      '数据与实验',
      '指标与结论',
    ],
    relationTypes: ['相关', '前置知识', '扩展', '支持', '冲突', '导致', '应用于', '属于'],
    stats: [
      { key: 'nodeCount', label: '知识节点' },
      { key: 'edgeCount', label: '已确认关系' },
      { key: 'paperCount', label: '来源论文' },
      { key: 'pendingNodeCount', label: '待审核知识' },
      { key: 'pendingEdgeCount', label: '待审核关系' },
    ],
    dataReady: true,
  },
  {
    key: 'literature',
    label: '文献知识',
    description: '以论文为核心，串联研究领域、研究主题、研究问题、背景、假设与贡献。',
    visualForm: '关系网络',
    nodeTypes: [
      '论文',
      '研究领域',
      '研究主题',
      '研究问题',
      '研究背景',
      '研究假设',
      '研究目标',
      '研究贡献',
    ],
    relationTypes: ['引用', '研究', '属于', '解决', '基于', '相关', '继承或扩展'],
    stats: [
      { key: 'paperCount', label: '论文数' },
      { key: 'topicCount', label: '研究主题数' },
      { key: 'questionCount', label: '研究问题数' },
      { key: 'paperLinkCount', label: '论文关联数' },
    ],
    dataReady: false,
  },
  {
    key: 'experiment',
    label: '实验过程',
    description: '按步骤还原数据来源、数据预处理、数据划分、实验配置、模型训练、评价指标与结果。',
    visualForm: '流程图',
    nodeTypes: [
      '数据集',
      '数据来源',
      '数据采集',
      '数据预处理',
      '数据划分',
      '实验配置',
      '模型训练',
      '实验模型',
      '评价指标',
      '实验结果',
    ],
    relationTypes: ['来源于', '经过预处理', '划分为', '输入', '输出', '使用', '评价', '得到', '包含'],
    stats: [
      { key: 'datasetCount', label: '数据集数' },
      { key: 'flowCount', label: '实验流程数' },
      { key: 'modelCount', label: '实验模型数' },
      { key: 'metricCount', label: '评价指标数' },
    ],
    dataReady: false,
  },
  {
    key: 'method',
    label: '技术方法',
    description: '梳理算法、模型、网络结构、技术模块与优化策略，以及它们之间的演进关系。',
    visualForm: '关系网络 + 演进时间线',
    nodeTypes: [
      '算法',
      '模型',
      '网络结构',
      '特征提取方法',
      '技术模块',
      '优化策略',
      '损失函数',
      '训练方法',
    ],
    relationTypes: ['基于', '改进', '扩展', '结合', '替代', '使用', '比较', '包含'],
    stats: [
      { key: 'algorithmCount', label: '算法数' },
      { key: 'modelCount', label: '模型数' },
      { key: 'techniqueRelationCount', label: '技术关系数' },
      { key: 'paperCount', label: '涉及论文数' },
    ],
    dataReady: false,
  },
  {
    key: 'conclusion',
    label: '结论证据',
    description: '聚焦研究假设、研究结论与实验证据，区分支持、反驳、验证和限制。',
    visualForm: '证据网络',
    nodeTypes: [
      '研究假设',
      '研究结论',
      '实验结果',
      '实验数据',
      '对比实验',
      '研究局限',
      '未来研究方向',
      '原文证据',
    ],
    relationTypes: ['支持', '反驳', '验证', '限制', '来源于', '推导出'],
    stats: [
      { key: 'conclusionCount', label: '结论数' },
      { key: 'evidenceCount', label: '证据数' },
      { key: 'supportCount', label: '支持关系数' },
      { key: 'rebuttalCount', label: '反驳关系数' },
    ],
    dataReady: false,
  },
]

const VIEW_MAP = new Map<GraphViewKey, GraphViewDefinition>(
  GRAPH_VIEWS.map((view) => [view.key, view]),
)

/** 默认视图：综合探索 */
export const DEFAULT_GRAPH_VIEW: GraphViewKey = 'overview'

export function isGraphViewKey(value: unknown): value is GraphViewKey {
  return typeof value === 'string' && VIEW_MAP.has(value as GraphViewKey)
}

/** 路由 query 可能为数组或空值，统一回落到默认视图 */
export function normalizeGraphViewKey(value: unknown): GraphViewKey {
  const raw = Array.isArray(value) ? value[0] : value
  return isGraphViewKey(raw) ? raw : DEFAULT_GRAPH_VIEW
}

export function graphViewOf(key: GraphViewKey): GraphViewDefinition {
  return VIEW_MAP.get(key) ?? GRAPH_VIEWS[0]
}

/** 文献知识图谱关注的实体类型，与后端 GraphViewCatalog 保持一致 */
export const LITERATURE_KNOWLEDGE_TYPES: string[] = [
  'PAPER',
  'RESEARCH_FIELD',
  'RESEARCH_TOPIC',
  'RESEARCH_PROBLEM',
  'QUESTION',
  'BACKGROUND',
  'HYPOTHESIS',
  'RESEARCH_GOAL',
  'CONTRIBUTION',
  'CONCEPT',
  'THEORY',
  'LIMITATION',
]

/** 文献知识图谱关注的关系类型，与后端 GraphViewCatalog 保持一致 */
export const LITERATURE_RELATION_TYPES: KnowledgeRelationType[] = [
  'RELATED_TO',
  'RESEARCHES',
  'CITES',
  'PART_OF',
  'SOLVES',
  'BASED_ON',
  'EXTENDS',
  'PREREQUISITE',
]

/** 实验过程图谱关注的实体类型，与后端 GraphViewCatalog 保持一致 */
export const EXPERIMENT_KNOWLEDGE_TYPES: string[] = [
  'PAPER',
  'DATASET',
  'DATA',
  'DATA_SOURCE',
  'DATA_COLLECTION',
  'DATA_PROCESSING',
  'DATA_SPLIT',
  'EXPERIMENT',
  'EXPERIMENT_CONFIG',
  'EXPERIMENT_MODEL',
  'EXPERIMENT_RESULT',
  'METRIC',
]

/** 实验过程图谱关注的关系类型，与后端 GraphViewCatalog 保持一致 */
export const EXPERIMENT_RELATION_TYPES: KnowledgeRelationType[] = [
  'DERIVED_FROM',
  'PROCESSED_BY',
  'INPUT_TO',
  'OUTPUTS',
  'USES',
  'EVALUATES',
  'YIELDS',
  'CONTAINS',
  'PART_OF',
]

/** 实验流程步骤：用于流程图分列、完整性检查与跨论文对比，不代表论文实际执行顺序 */
export interface ExperimentFlowStage {
  key: string
  label: string
  types: string[]
}

export const EXPERIMENT_FLOW_STAGES: ExperimentFlowStage[] = [
  { key: 'source', label: '数据来源', types: ['DATA_SOURCE'] },
  { key: 'collection', label: '数据采集', types: ['DATA_COLLECTION'] },
  { key: 'dataset', label: '数据集', types: ['DATASET', 'DATA'] },
  { key: 'processing', label: '数据预处理', types: ['DATA_PROCESSING'] },
  { key: 'split', label: '数据划分', types: ['DATA_SPLIT'] },
  { key: 'config', label: '实验配置', types: ['EXPERIMENT_CONFIG', 'EXPERIMENT'] },
  { key: 'model', label: '实验模型', types: ['EXPERIMENT_MODEL'] },
  { key: 'metric', label: '评价指标', types: ['METRIC'] },
  { key: 'result', label: '实验结果', types: ['EXPERIMENT_RESULT'] },
]

/** 流程图阶段序号：来源论文在前，数据与实验步骤依次向后，结果收尾 */
export const EXPERIMENT_STAGE_ORDER: Record<string, number> = {
  PAPER: 0,
  DATA_SOURCE: 1,
  DATA_COLLECTION: 2,
  DATASET: 3,
  DATA: 3,
  DATA_PROCESSING: 4,
  DATA_SPLIT: 5,
  EXPERIMENT_CONFIG: 6,
  EXPERIMENT: 6,
  EXPERIMENT_MODEL: 7,
  METRIC: 8,
  EXPERIMENT_RESULT: 9,
}

/** 流程图布局使用的阶段索引，未知类型回到第一列，不猜测流程位置 */
export function experimentStageOf(node: GraphNode): number {
  return EXPERIMENT_STAGE_ORDER[node.knowledgeType] ?? 0
}

/** 技术方法图谱关注的实体类型，与后端 GraphViewCatalog 保持一致 */
export const METHOD_KNOWLEDGE_TYPES: string[] = [
  'PAPER',
  'CONCEPT',
  'THEORY',
  'FORMULA',
  'METHOD',
  'ALGORITHM',
  'MODEL',
  'NETWORK_STRUCTURE',
  'TECH_MODULE',
  'OPTIMIZATION_STRATEGY',
  'LOSS_FUNCTION',
  'TRAINING_METHOD',
  'FEATURE_EXTRACTION',
]

/** 技术方法图谱关注的关系类型，与后端 GraphViewCatalog 保持一致 */
export const METHOD_RELATION_TYPES: KnowledgeRelationType[] = [
  'BASED_ON',
  'IMPROVES',
  'EXTENDS',
  'COMBINES',
  'REPLACES',
  'USES',
  'COMPARES',
  'CONTAINS',
  'PART_OF',
  'PREREQUISITE',
  'APPLIES_TO',
]

/** 结论证据图谱关注的实体类型，与后端 GraphViewCatalog 保持一致 */
export const CONCLUSION_KNOWLEDGE_TYPES: string[] = [
  'PAPER',
  'RESEARCH_PROBLEM',
  'HYPOTHESIS',
  'EXPERIMENT_RESULT',
  'METRIC',
  'FINDING',
  'RESEARCH_CONCLUSION',
  'LIMITATION',
  'FUTURE_DIRECTION',
]

/** 结论证据图谱关注的关系类型，与后端 GraphViewCatalog 保持一致 */
export const CONCLUSION_RELATION_TYPES: KnowledgeRelationType[] = [
  'SUPPORTS',
  'REFUTES',
  'VERIFIES',
  'LIMITS',
  'DERIVED_FROM',
  'DERIVES',
  'CONTRASTS',
  'CAUSES',
]

