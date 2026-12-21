/** 报告类型：单篇分析 / 多文献比较 */
export type ReportType = 'PAPER_ANALYSIS' | 'PAPER_COMPARE'

/** 导出格式：Markdown / Word / PDF */
export type ReportExportFormat = 'markdown' | 'docx' | 'pdf'

/** 分析报告详情，content 为结构化 JSON 对象 */
export interface AnalysisReport {
  id: number
  projectId: number | null
  reportType: ReportType
  title: string
  sourceIds: number[]
  content: Record<string, unknown> | null
  remark: string | null
  status: string
  modelName: string | null
  version: number
  createdAt: string
  updatedAt: string
}

/** 历史版本 */
export interface ReportVersion {
  id: number
  version: number
  title: string
  content: Record<string, unknown> | null
  changeNote: string | null
  createdAt: string
}

/** 在分析报告页面主动生成报告的请求 */
export interface ReportGeneratePayload {
  projectId: number
  reportType: ReportType
  paperIds: number[]
}

/** 编辑请求：content 为空表示只改标题/批注，不产生新版本 */
export interface ReportUpdatePayload {
  title?: string
  content?: Record<string, unknown> | null
  remark?: string | null
  changeNote?: string
}

export const REPORT_TYPE_LABELS: Record<ReportType, string> = {
  PAPER_ANALYSIS: '单篇文献分析',
  PAPER_COMPARE: '多文献比较',
}

/** 导出选项：扩展名与后端 Content-Disposition 保持一致 */
export const REPORT_EXPORT_OPTIONS: Array<{
  value: ReportExportFormat
  label: string
  extension: string
}> = [
  { value: 'markdown', label: 'Markdown', extension: 'md' },
  { value: 'docx', label: 'Word', extension: 'docx' },
  { value: 'pdf', label: 'PDF', extension: 'pdf' },
]
