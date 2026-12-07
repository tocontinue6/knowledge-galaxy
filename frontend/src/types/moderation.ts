/** 举报资源类型，与后端 ModerationReportService 一致 */
export type ReportResourceType = 'KNOWLEDGE' | 'ACHIEVEMENT' | 'PAPER'

export type ReportStatus = 'PENDING' | 'RESOLVED' | 'DISMISSED'

export interface ReportItem {
  id: number
  reporterId: number
  reporterName: string
  resourceType: ReportResourceType
  resourceId: number
  resourceTitle: string | null
  projectId: number | null
  reason: string
  description: string | null
  status: ReportStatus
  handlerId: number | null
  handlerName: string | null
  handledAt: string | null
  handleNote: string | null
  createdAt: string
}

export const REPORT_STATUS_LABELS: Record<ReportStatus, string> = {
  PENDING: '待处理',
  RESOLVED: '已下架',
  DISMISSED: '已驳回',
}

export const REPORT_RESOURCE_LABELS: Record<ReportResourceType, string> = {
  KNOWLEDGE: '知识条目',
  ACHIEVEMENT: '科研成果',
  PAPER: '文献',
}

export const REPORT_REASON_OPTIONS = [
  '内容不实或误导',
  '侵犯版权',
  '包含敏感信息',
  '涉嫌抄袭',
  '其他违规内容',
]
