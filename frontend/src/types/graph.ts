/** 知识关系类型，与后端 KnowledgeGraphService.RELATION_TYPES 一致 */
export type KnowledgeRelationType =
  | 'RELATED_TO'
  | 'PREREQUISITE'
  | 'EXTENDS'
  | 'SUPPORTS'
  | 'CONTRASTS'
  | 'CAUSES'
  | 'APPLIES_TO'
  | 'PART_OF'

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

/** 图谱数据 */
export interface KnowledgeGraph {
  nodes: GraphNode[]
  edges: GraphEdge[]
  stats: GraphStats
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
}

export const KNOWLEDGE_TYPE_LABELS: Record<string, string> = {
  RESEARCH_PROBLEM: '研究问题',
  BACKGROUND: '研究背景',
  CONCEPT: '概念',
  METHOD: '方法',
  DATASET: '数据集',
  DATA_PROCESSING: '数据处理',
  EXPERIMENT: '实验设计',
  METRIC: '评价指标',
  FINDING: '发现',
  CONTRIBUTION: '创新贡献',
  LIMITATION: '局限',
  THEORY: '理论',
  DATA: '数据',
  FORMULA: '公式',
  HYPOTHESIS: '假设',
  QUESTION: '问题',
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
