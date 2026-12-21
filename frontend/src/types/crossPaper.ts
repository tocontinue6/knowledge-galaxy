/** 跨论文知识关联与联合阅读：与后端 CrossPaperDtos 契约保持一致 */

export type CrossPaperMatchType = 'SAME_ENTITY' | 'FAMILY_MEMBER' | 'VERSION_VARIANT' | string

export interface CrossPaperEntityInfo {
  entityId: number
  canonicalName: string
  knowledgeType: string
  knowledgeCategory: string
  entityLevel: 'SPECIFIC' | 'FAMILY' | string
  definition: string | null
  familyName: string | null
  familyId: number | null
}

export interface CrossPaperRelatedPaperItem {
  paperId: number
  title: string
  relevanceScore: number
  relevanceLabel: string
  matchType: CrossPaperMatchType
  matchTypeLabel: string
  confidence: number
  matchReason: string | null
  evidenceCount: number
  matchedNodeTitle: string | null
  matchedNodeId: number | null
}

export interface CrossPaperRelatedPapers {
  projectId: number
  paperId: number
  nodeId: number
  nodeTitle: string
  knowledgeType: string
  status: 'MATCHING' | 'MATCHED' | string
  matching: boolean
  taskId: number | null
  entity: CrossPaperEntityInfo | null
  matchType: CrossPaperMatchType | null
  matchTypeLabel: string | null
  confidence: number | null
  matchReason: string | null
  relatedPapers: CrossPaperRelatedPaperItem[]
}

export interface JointReadingEvidenceItem {
  evidenceId: number
  nodeId: number | null
  nodeTitle: string | null
  nodeKnowledgeType: string | null
  matchType: CrossPaperMatchType | null
  matchTypeLabel: string | null
  evidenceNature: string
  sourceKind: string
  chunkId: number | null
  pageNumber: number | null
  section: string | null
  evidenceText: string | null
  reasoning: string | null
  needsConfirmation: boolean
}

export interface JointReadingPaperItem {
  paperId: number
  title: string
  fileId: number | null
  fileType: string | null
  pageCount: number | null
  matchType: CrossPaperMatchType | null
  matchTypeLabel: string | null
  relevanceScore: number
  evidences: JointReadingEvidenceItem[]
}

export interface JointReadingData {
  projectId: number
  entityId: number
  canonicalName: string
  knowledgeType: string
  entityLevel: string
  definition: string | null
  familyName: string | null
  nodeId: number
  nodeTitle: string
  sourcePaperId: number
  papers: JointReadingPaperItem[]
}

export interface CompareEvidenceRef {
  paperId: number
  pageNumber: number | null
  quote: string
}

export interface ComparePaperUsage {
  paperId: number
  title: string
  usage: string
}

export interface ComparePoint {
  text: string
  paperIds: number[]
  evidenceRefs: CompareEvidenceRef[]
}

export interface CompareAnalysisResult {
  entityId: number
  canonicalName: string
  papers: ComparePaperUsage[]
  commonalities: ComparePoint[]
  differences: ComparePoint[]
  note: string | null
}

export interface CrossPaperMatchTask {
  crossTaskId: number
  taskId: number | null
  projectId: number
  paperId: number | null
  scope: string
  status: string
}
