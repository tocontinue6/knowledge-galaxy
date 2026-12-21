import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type {
  AnalysisReport,
  ReportExportFormat,
  ReportGeneratePayload,
  ReportType,
  ReportUpdatePayload,
  ReportVersion,
} from '@/types/report'

/** 在分析报告页面主动生成单篇分析或多文献比较报告 */
export function generateReport(payload: ReportGeneratePayload): Promise<AnalysisReport> {
  return http.post<AnalysisReport>('/v1/reports/generate', payload)
}

/** 我的分析报告列表 */
export function fetchReports(params: {
  type?: ReportType | ''
  projectId?: number | null
  keyword?: string
  pageNum?: number
  pageSize?: number
}): Promise<PageResult<AnalysisReport>> {
  const query: Record<string, unknown> = {
    pageNum: params.pageNum ?? 1,
    pageSize: params.pageSize ?? 20,
  }
  if (params.type) {
    query.type = params.type
  }
  if (params.projectId) {
    query.projectId = params.projectId
  }
  if (params.keyword && params.keyword.trim()) {
    query.keyword = params.keyword.trim()
  }
  return http.get<PageResult<AnalysisReport>>('/v1/reports', query)
}

export function fetchReport(id: number): Promise<AnalysisReport> {
  return http.get<AnalysisReport>(`/v1/reports/${id}`)
}

/** 编辑正文/标题/批注：正文变更时后端追加版本 */
export function updateReport(id: number, payload: ReportUpdatePayload): Promise<AnalysisReport> {
  return http.put<AnalysisReport>(`/v1/reports/${id}`, payload)
}

export function deleteReport(id: number): Promise<void> {
  return http.delete<void>(`/v1/reports/${id}`)
}

export function fetchReportVersions(id: number): Promise<ReportVersion[]> {
  return http.get<ReportVersion[]>(`/v1/reports/${id}/versions`)
}

export function restoreReportVersion(id: number, versionId: number): Promise<AnalysisReport> {
  return http.post<AnalysisReport>(`/v1/reports/${id}/versions/${versionId}/restore`)
}

/** 下载报告文件 */
export function downloadReport(id: number, format: ReportExportFormat): Promise<ArrayBuffer> {
  return http.download(`/v1/reports/${id}/export?format=${format}`)
}
