/** 单篇论文研究主线流程图：与后端 PaperMainline* 接口契约保持一致 */

export type PaperMainlineStage =
  | 'PROBLEM'
  | 'METHOD'
  | 'EXPERIMENT_DESIGN'
  | 'RESULT'
  | 'CONCLUSION'

export type PaperMainlineStatus = 'GENERATING' | 'READY' | 'FAILED' | 'ARCHIVED'

export type PaperMainlineMethodMark =
  | 'EXISTING'
  | 'IMPROVED'
  | 'INNOVATIVE'
  | 'COMBINED'
  | 'UNCONFIRMED'

export type PaperMainlineEdgeType = 'FLOW' | 'BRANCH' | 'MERGE' | 'VERIFY'

export interface PaperMainlineNodeItem {
  id: number
  stage: PaperMainlineStage
  title: string
  summary: string | null
  content: string | null
  methodMark: PaperMainlineMethodMark | null
  methodMarkReason: string | null
  originFormalNodeId: number | null
  needsConfirmation: boolean
  sortOrder: number
}

export interface PaperMainlineEdgeItem {
  id: number
  sourceNodeId: number
  targetNodeId: number
  edgeType: PaperMainlineEdgeType
  label: string | null
  description: string | null
  originFormalRelationId: number | null
  needsConfirmation: boolean
  sortOrder: number
}

export interface PaperMainlineEvidenceItem {
  id: number
  nodeId: number | null
  edgeId: number | null
  formalEvidenceId: number | null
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

export interface PaperMainlineVersionItem {
  id: number
  versionNo: number
  status: PaperMainlineStatus
  sourceFormalId: number | null
  sourceFormalRevision: number | null
  sourceFormalUpdatedAt: string | null
  modelName: string | null
  editedByUser: boolean
  nodeCount: number
  edgeCount: number
  createdAt: string | null
  updatedAt: string | null
  errorMessage: string | null
}

export interface PaperMainlineDetail {
  mainlineId: number
  projectId: number
  paperId: number
  versionNo: number
  status: PaperMainlineStatus
  sourceFormalId: number | null
  sourceFormalRevision: number | null
  sourceFormalUpdatedAt: string | null
  currentFormalRevision: number | null
  stale: boolean
  staleReason: string | null
  modelName: string | null
  editedByUser: boolean
  createdAt: string | null
  updatedAt: string | null
  validation: Record<string, unknown> | null
  errorMessage: string | null
  nodeCount: number
  edgeCount: number
  evidenceCount: number
  nodes: PaperMainlineNodeItem[]
  edges: PaperMainlineEdgeItem[]
  evidence: PaperMainlineEvidenceItem[]
  versions: PaperMainlineVersionItem[]
}

export interface PaperMainlineNodePayload {
  stage?: PaperMainlineStage
  title?: string
  summary?: string | null
  content?: string | null
  methodMark?: string | null
  methodMarkReason?: string | null
  needsConfirmation?: boolean
  sortOrder?: number
  originFormalNodeId?: number | null
}

export interface PaperMainlineEdgePayload {
  sourceNodeId?: number
  targetNodeId?: number
  edgeType?: PaperMainlineEdgeType
  label?: string | null
  description?: string | null
  needsConfirmation?: boolean
  sortOrder?: number
  originFormalRelationId?: number | null
}
