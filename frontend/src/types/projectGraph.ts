/** 项目级多论文知识图谱类型（与后端 ProjectGraphDtos 对应） */

export type ProjectGraphStatus = 'NOT_CREATED' | 'BUILDING' | 'DRAFT' | 'PUBLISHED' | 'FAILED'
export type ProjectGraphVersionStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED' | 'FAILED'
export type ProjectGraphBuildType = 'FULL' | 'INCREMENTAL'
export type ProjectGraphReviewStatus = 'PENDING' | 'CONFIRMED' | 'REJECTED'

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

export interface ProjectGraphBuildRequest {
  graphName?: string
  researchTopic?: string
  description?: string
  scopeType: 'ALL' | 'CUSTOM'
  paperIds?: number[]
  buildType: 'FULL' | 'INCREMENTAL'
}

export interface ProjectGraphBuildResponse {
  graphId: number
  versionId: number
  taskId: number
}

export interface ProjectGraphVersion {
  id: number
  graphId: number
  projectId: number
  versionNo: number
  baseVersionId: number | null
  buildType: ProjectGraphBuildType
  status: ProjectGraphVersionStatus
  sourcePaperCount: number
  nodeCount: number
  relationCount: number
  errorMessage: string | null
  buildConfig: string | null
  createdAt: string
  publishedAt: string | null
  publishedBy: number | null
  sourcePaperIds: number[]
}

export interface ProjectGraphNodeSource {
  paperId: number
  sourceFormalNodeId: number
}

export interface ProjectGraphNode {
  id: number
  nodeKey: string
  name: string
  normalizedName: string
  aliases: string[]
  nodeType: string
  description: string | null
  confidence: number | null
  reviewStatus: ProjectGraphReviewStatus
  sources: ProjectGraphNodeSource[]
}

export interface ProjectGraphRelationSource {
  paperId: number
  sourceFormalRelationId: number | null
  evidenceText: string | null
  evidenceNature: string | null
  confidence: number | null
}

export interface ProjectGraphRelation {
  id: number
  relationKey: string
  sourceNodeId: number
  targetNodeId: number
  relationType: string
  relationCategory: string
  sourceType: string
  confidence: number | null
  reviewStatus: ProjectGraphReviewStatus
  description: string | null
  sources: ProjectGraphRelationSource[]
}

export interface ProjectGraphMergeCandidate {
  id: number
  versionId: number
  sourceNodeId: number
  sourceNodeName: string | null
  targetNodeId: number
  targetNodeName: string | null
  similarity: number | null
  reason: string | null
  status: 'PENDING' | 'ACCEPTED' | 'REJECTED'
  createdAt: string
}

export interface ProjectGraphVersionGraph {
  versionId: number
  graphId: number
  status: ProjectGraphVersionStatus
  nodes: ProjectGraphNode[]
  relations: ProjectGraphRelation[]
  mergeCandidates: ProjectGraphMergeCandidate[]
}

export interface ProjectGraphUpdateSuggestion {
  id: number
  graphId: number
  basedVersionId: number
  newPaperIds: number[]
  matchedEntityCount: number
  newEntityCount: number
  newRelationCount: number
  status: 'UPDATE_AVAILABLE' | 'DISMISSED'
  createdAt: string
  updatedAt: string | null
}

export interface ProjectGraphSummary {
  graphId: number | null
  name: string
  researchTopic: string | null
  description: string | null
  status: ProjectGraphStatus
  updateStatus: 'NO_UPDATE' | 'UPDATE_AVAILABLE'
  publishedVersion: ProjectGraphVersion | null
  latestDraftVersion: ProjectGraphVersion | null
  updateSuggestion: ProjectGraphUpdateSuggestion | null
}

export interface ProjectGraphPaper {
  paperId: number
  title: string
  parseStatus: string
  knowledgeStatus: string
  formalId: number | null
  formalRevision: number | null
  eligible: boolean
  inPublishedVersion: boolean
}

export interface ProjectGraphNodeUpdatePayload {
  name?: string
  nodeType?: string
  aliases?: string[]
  description?: string
  reviewStatus?: ProjectGraphReviewStatus
}

export interface ProjectGraphRelationUpdatePayload {
  description?: string
  reviewStatus?: ProjectGraphReviewStatus
}

export interface ProjectGraphNodeDiff {
  id: number
  nodeKey: string
  name: string
  nodeType: string
  reviewStatus: string
}

export interface ProjectGraphRelationDiff {
  id: number
  relationKey: string
  sourceName: string | null
  targetName: string | null
  relationType: string
  reviewStatus: string
}

export interface ProjectGraphVersionCompare {
  fromVersionId: number
  toVersionId: number
  addedNodes: ProjectGraphNodeDiff[]
  removedNodes: ProjectGraphNodeDiff[]
  changedNodes: ProjectGraphNodeDiff[]
  addedRelations: ProjectGraphRelationDiff[]
  removedRelations: ProjectGraphRelationDiff[]
  changedRelations: ProjectGraphRelationDiff[]
}
