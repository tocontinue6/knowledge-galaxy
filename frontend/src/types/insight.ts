/** 科研空白类型与状态，与后端 ResearchGapService 一致 */
export type GapType = 'RESEARCH_GAP' | 'HYPOTHESIS' | 'DIRECTION'

export type GapStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'ARCHIVED'

/** 空白证据：可跳转阅读器定位 */
export interface GapEvidence {
  paperId: number
  pageNumber: number | null
  evidenceText: string | null
}

/** 科研空白 */
export interface ResearchGap {
  id: number
  projectId: number
  title: string
  description: string
  gapType: GapType
  rationale: string | null
  feasibility: string | null
  potentialValue: string | null
  confidence: number | null
  status: GapStatus
  evidence: GapEvidence[]
  modelName: string | null
  corrected: boolean
  correctedBy: number | null
  correctedAt: string | null
  correctionNote: string | null
  createdAt: string
  updatedAt: string
}

export interface ResearchGapCreatePayload {
  title: string
  description: string
  gapType: GapType
  rationale?: string
  feasibility?: string
  potentialValue?: string
  evidence?: GapEvidence[]
}

export interface ResearchGapUpdatePayload {
  title?: string
  description?: string
  gapType?: GapType
  rationale?: string | null
  feasibility?: string | null
  potentialValue?: string | null
  correctionNote?: string | null
}

export const GAP_TYPE_LABELS: Record<GapType, string> = {
  RESEARCH_GAP: '研究空白',
  HYPOTHESIS: '可检验假设',
  DIRECTION: '研究方向',
}

export const GAP_STATUS_LABELS: Record<GapStatus, string> = {
  PENDING: '待确认',
  APPROVED: '已确认',
  REJECTED: '已驳回',
  ARCHIVED: '已归档',
}
