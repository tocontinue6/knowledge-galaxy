import type { KnowledgeSource } from '@/types/knowledge'

/** 图谱视图标识，与后端 GraphViewType 一致；同一实体可出现在多个视图中 */
export type GraphViewKey = 'overview' | 'literature' | 'experiment' | 'method' | 'conclusion'

/** 图谱查询参数：视图、关键词、论文、类型、审核状态与局部子图 */
export interface GraphQueryOptions {
  includePendingRelations?: boolean
  view?: GraphViewKey
  keyword?: string
  paperId?: number | null
  knowledgeType?: string
  relationType?: KnowledgeRelationType | ''
  reviewStatus?: string
  nodeId?: number | null
  depth?: number
  limit?: number
}

/** 知识关系类型，与后端 KnowledgeRelationTypes 注册表一致；方向固定为 source → target */
export type KnowledgeRelationType =
  | 'RELATED_TO'
  | 'PREREQUISITE'
  | 'EXTENDS'
  | 'SUPPORTS'
  | 'CONTRASTS'
  | 'CAUSES'
  | 'APPLIES_TO'
  | 'PART_OF'
  | 'RESEARCHES'
  | 'CITES'
  | 'SOLVES'
  | 'BASED_ON'
  | 'IMPROVES'
  | 'COMBINES'
  | 'REPLACES'
  | 'USES'
  | 'INPUT_TO'
  | 'OUTPUTS'
  | 'PROCESSED_BY'
  | 'EVALUATES'
  | 'YIELDS'
  | 'REFUTES'
  | 'VERIFIES'
  | 'LIMITS'
  | 'DERIVED_FROM'
  | 'DERIVES'
  | 'COMPARES'
  | 'CONTAINS'

export type KnowledgeReviewStatus = 'PENDING' | 'APPROVED' | 'REJECTED'

export type RelationSourceType = 'MANUAL' | 'AI_SUGGESTED' | 'AI_DRAFT'

/** 关系判断方式：原文明确陈述 / AI 归纳推断 */
export type RelationJudgmentType = 'EXPLICIT' | 'INFERRED'

/** 图谱节点 */
export interface GraphNode {
  id: number
  title: string
  knowledgeType: string
  reviewStatus: string
  confidence: number | null
  sourceCount: number
  degree: number
  published?: boolean
}

/** 图谱边 */
export interface GraphEdge {
  id: number
  sourceId: number
  targetId: number
  relationType: KnowledgeRelationType
  label: string | null
  sourceType: RelationSourceType
  reviewStatus: string
  confidence: number | null
  description?: string | null
  paperId?: number | null
  evidenceText?: string | null
  evidencePage?: number | null
  evidenceChunkId?: number | null
  judgmentType?: RelationJudgmentType | null
  published?: boolean
}

/** 图谱统计 */
export interface GraphStats {
  nodeCount: number
  approvedNodeCount: number
  pendingNodeCount: number
  edgeCount: number
  pendingEdgeCount: number
}

/** 图谱数据：viewStats 的键与视图注册表的统计槽位一致 */
export interface KnowledgeGraph {
  nodes: GraphNode[]
  edges: GraphEdge[]
  stats: GraphStats
  view?: GraphViewKey
  viewStats?: Record<string, number>
  truncated?: boolean
}

/** 关系路径节点摘要 */
export interface GraphPathNode {
  id: number
  title: string
  knowledgeType: string
  reviewStatus: string
}

/** 关系路径上的一条边：保留原始关系方向与主证据 */
export interface GraphPathEdge {
  relationId: number
  sourceId: number
  targetId: number
  sourceTitle: string
  targetTitle: string
  relationType: KnowledgeRelationType
  label: string | null
  description: string | null
  sourceType: RelationSourceType
  reviewStatus: string
  judgmentType: RelationJudgmentType | null
  confidence: number | null
  paperId: number | null
  paperTitle: string | null
  evidenceText: string | null
  evidencePage: number | null
  evidenceChunkId: number | null
}

export interface GraphPath {
  nodeIds: number[]
  depth: number
  edges: GraphPathEdge[]
}

export interface GraphPathExploreResult {
  sourceId: number
  targetId: number
  maxDepth: number
  truncated: boolean
  nodes: GraphPathNode[]
  paths: GraphPath[]
}

/** 跨论文匹配只来自明确关系与来源证据，不含语义相似度 */
export interface CrossPaperMatch {
  paperId: number
  knowledgeId: number
  knowledgeTitle: string
  knowledgeType: string
  relationId: number | null
  relationType: KnowledgeRelationType | null
  relationDirection: 'OUT' | 'IN' | 'SELF'
  judgmentType: string | null
  reviewStatus: string | null
  evidenceText: string | null
  evidencePage: number | null
  evidenceChunkId: number | null
}

export interface CrossPaperItem {
  paperId: number
  title: string
  publicationYear: number | null
  matches: CrossPaperMatch[]
}

export interface CrossPaperGroup {
  key: string
  label: string
  description: string
  papers: CrossPaperItem[]
}

export interface CrossPaperExploreResult {
  knowledgeId: number
  title: string
  knowledgeType: string
  scopeNote: string
  groups: CrossPaperGroup[]
}

/** 知识关系（审核面板与详情使用） */
export interface KnowledgeRelation {
  id: number
  projectId: number
  sourceKnowledgeId: number
  targetKnowledgeId: number
  sourceTitle: string
  targetTitle: string
  relationType: KnowledgeRelationType
  label: string | null
  description: string | null
  sourceType: RelationSourceType
  reviewStatus: string
  confidence: number | null
  paperId: number | null
  evidenceText: string | null
  evidencePage?: number | null
  evidenceChunkId?: number | null
  judgmentType?: RelationJudgmentType | null
  createdAt: string
  updatedAt: string
}

export interface KnowledgeRelationCreatePayload {
  sourceKnowledgeId: number
  targetKnowledgeId: number
  relationType: KnowledgeRelationType
  label?: string
  description?: string
  paperId?: number | null
  evidenceText?: string
}

/** 关系详情：关系本身与可追溯的多条原文证据 */
export interface KnowledgeRelationDetail {
  relation: KnowledgeRelation
  evidence: KnowledgeSource[]
}

export interface KnowledgeRelationUpdatePayload {
  relationType?: KnowledgeRelationType
  label?: string
  description?: string
}

export interface RelationSuggestResult {
  createdCount: number
  relations: KnowledgeRelation[]
}

/** 图谱导入节点：id 可选，标题必填 */
export interface GraphImportNode {
  id?: number
  title: string
  content?: string
  knowledgeType?: string
  reviewStatus?: string
}

/** 图谱导入关系：端点可用 id 或标题指定 */
export interface GraphImportEdge {
  sourceId?: number
  targetId?: number
  sourceTitle?: string
  targetTitle?: string
  relationType?: KnowledgeRelationType
  label?: string
  description?: string
  confidence?: number
}

export interface GraphImportPayload {
  nodes: GraphImportNode[]
  edges: GraphImportEdge[]
}

export interface GraphImportResult {
  createdNodes: number
  reusedNodes: number
  createdEdges: number
  skippedEdges: number
}

/** 关系类型中文名与说明，供表单和图例复用 */
export const RELATION_TYPE_LABELS: Record<KnowledgeRelationType, string> = {
  RELATED_TO: '相关',
  PREREQUISITE: '前置知识',
  EXTENDS: '扩展',
  SUPPORTS: '支持',
  CONTRASTS: '冲突',
  CAUSES: '导致',
  APPLIES_TO: '应用于',
  PART_OF: '属于',
  RESEARCHES: '研究',
  CITES: '引用',
  SOLVES: '解决',
  BASED_ON: '基于',
  IMPROVES: '改进',
  COMBINES: '结合',
  REPLACES: '替代',
  USES: '使用',
  INPUT_TO: '输入',
  OUTPUTS: '输出',
  PROCESSED_BY: '经过',
  EVALUATES: '评价',
  YIELDS: '得到',
  REFUTES: '反驳',
  VERIFIES: '验证',
  LIMITS: '限制',
  DERIVED_FROM: '来源于',
  DERIVES: '推导出',
  COMPARES: '比较',
  CONTAINS: '包含',
}

export const KNOWLEDGE_TYPE_LABELS: Record<string, string> = {
  PAPER: '论文',
  RESEARCH_FIELD: '研究领域',
  RESEARCH_TOPIC: '研究主题',
  RESEARCH_PROBLEM: '研究问题',
  QUESTION: '问题',
  BACKGROUND: '研究背景',
  HYPOTHESIS: '假设',
  RESEARCH_GOAL: '研究目标',
  CONCEPT: '概念',
  THEORY: '理论',
  FORMULA: '公式',
  METHOD: '方法',
  ALGORITHM: '算法',
  MODEL: '模型',
  NETWORK_STRUCTURE: '网络结构',
  TECH_MODULE: '技术模块',
  OPTIMIZATION_STRATEGY: '优化策略',
  LOSS_FUNCTION: '损失函数',
  TRAINING_METHOD: '训练方法',
  FEATURE_EXTRACTION: '特征提取',
  DATASET: '数据集',
  DATA: '数据',
  DATA_SOURCE: '数据来源',
  DATA_COLLECTION: '数据采集',
  DATA_PROCESSING: '数据预处理',
  DATA_SPLIT: '数据划分',
  EXPERIMENT: '实验设计',
  EXPERIMENT_CONFIG: '实验配置',
  EXPERIMENT_MODEL: '实验模型',
  EXPERIMENT_RESULT: '实验结果',
  METRIC: '评价指标',
  FINDING: '发现',
  RESEARCH_CONCLUSION: '研究结论',
  CONTRIBUTION: '创新贡献',
  LIMITATION: '局限',
  FUTURE_DIRECTION: '未来研究方向',
  NOTE: '笔记',
}

/** 知识图谱版本摘要 */
export interface GraphVersion {
  id: number
  projectId: number
  versionNo: number
  changeNote: string | null
  nodeCount: number
  edgeCount: number
  createdBy: number | null
  creatorName: string
  createdAt: string
  publishStatus?: 'DRAFT' | 'PUBLISHED'
  publishedAt?: string | null
  publishedBy?: number | null
  publisherName?: string | null
}

/** 版本对比节点 */
export interface GraphVersionNodeItem {
  id: number
  title: string | null
  knowledgeType: string | null
}

/** 版本对比节点变化 */
export interface GraphVersionNodeChange {
  id: number
  title: string | null
  before: string
  after: string
}

/** 版本对比关系 */
export interface GraphVersionEdgeItem {
  sourceId: number
  targetId: number
  relationType: string | null
  label: string | null
}

/** 图谱版本对比结果 */
export interface GraphVersionCompare {
  from: GraphVersion
  to: GraphVersion
  addedNodes: GraphVersionNodeItem[]
  removedNodes: GraphVersionNodeItem[]
  changedNodes: GraphVersionNodeChange[]
  addedEdges: GraphVersionEdgeItem[]
  removedEdges: GraphVersionEdgeItem[]
}
