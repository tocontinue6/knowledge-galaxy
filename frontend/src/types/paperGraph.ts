/** 单篇论文知识图谱：与后端阶段 3/4 接口契约保持一致 */

export type PaperGraphScope = 'DRAFT' | 'FORMAL'

export type PaperGraphDraftStatus = 'GENERATING' | 'DRAFT' | 'FAILED' | 'APPROVED'

export type PaperGraphAttributes = Record<string, unknown>

export interface PaperGraphNodeItem {
  id: number
  parentId: number | null
  board: string | null
  knowledgeType: string
  title: string
  summary: string | null
  content: string | null
  claimNature: 'AUTHOR_EXPLICIT' | 'AI_ANALYSIS' | string
  methodNature: string | null
  attributes: PaperGraphAttributes
  confidence: number | null
  needsConfirmation: boolean
  sortOrder: number
  originNodeId?: number | null
}

export interface PaperGraphRelationItem {
  id: number
  sourceNodeId: number
  targetNodeId: number
  relationKind: 'HIERARCHY' | 'SEMANTIC' | string
  relationType: string
  label: string | null
  description: string | null
  evidenceNature: 'DIRECT' | 'INFERRED' | string | null
  confidence: number | null
  needsConfirmation: boolean
}

export interface PaperGraphEvidenceItem {
  id: number
  nodeId: number | null
  relationId: number | null
  evidenceNature: 'DIRECT' | 'INFERRED' | string
  sourceKind: 'PARAGRAPH' | 'FIGURE' | 'TABLE' | 'FORMULA' | string
  chunkId: number | null
  pageNumber: number | null
  section: string | null
  evidenceText: string | null
  reasoning: string | null
  evidenceLevel: 'SUPPORTED' | 'TO_VERIFY' | string | null
  needsConfirmation: boolean
}

/** 草稿节点编辑请求（字段为空表示保持原值） */
export interface PaperGraphNodeUpdatePayload {
  parentId?: number | null
  board?: string | null
  knowledgeType?: string
  title?: string
  summary?: string | null
  content?: string | null
  claimNature?: string
  methodNature?: string | null
  attributes?: PaperGraphAttributes
  needsConfirmation?: boolean
  sortOrder?: number
}

/** 草稿语义关联编辑请求 */
export interface PaperGraphRelationUpdatePayload {
  sourceNodeId?: number
  targetNodeId?: number
  relationType?: string
  description?: string
  evidenceNature?: string | null
  confidence?: number | null
  needsConfirmation?: boolean
}

/** 草稿证据新增/编辑请求 */
export interface PaperGraphEvidencePayload {
  nodeId?: number | null
  relationId?: number | null
  evidenceNature?: string
  sourceKind?: string
  chunkId?: number | null
  pageNumber?: number | null
  section?: string | null
  evidenceText?: string | null
  reasoning?: string | null
  evidenceLevel?: string | null
  needsConfirmation?: boolean
}

/** 节点简要信息中的受控语义关联视图模型 */
export interface PaperGraphSemanticRelationItem {
  id: number
  label: string
  description: string
  direction: 'out' | 'in' | 'both'
  otherId: number
  otherTitle: string
  evidenceNature: string
}

export interface PaperGraphDetail {
  scope: PaperGraphScope
  projectId: number
  paperId: number
  draftId: number | null
  formalId: number | null
  status: string
  revision: number | null
  approvedDraftId: number | null
  approvedBy: number | null
  approvedAt: string | null
  modelName: string | null
  editedByUser: boolean | null
  createdAt: string | null
  updatedAt: string | null
  validation: Record<string, unknown> | null
  nodeCount: number
  relationCount: number
  evidenceCount: number
  nodes: PaperGraphNodeItem[]
  relations: PaperGraphRelationItem[]
  evidence: PaperGraphEvidenceItem[]
}
