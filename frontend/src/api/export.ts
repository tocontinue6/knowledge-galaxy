import { http } from '@/request/http'
import type { ProjectExportOption, ProjectExportFormat } from '@/types/export'

/** 可选的导出格式，扩展名与后端 Content-Disposition 中的文件名保持一致 */
export const PROJECT_EXPORT_OPTIONS: ProjectExportOption[] = [
  {
    value: 'json',
    label: 'JSON',
    description: '结构化全量数据，适合二次处理或导入其他系统',
    extension: 'json',
    contentType: 'application/json',
  },
  {
    value: 'csv',
    label: 'CSV',
    description: '表格数据，可直接用 Excel 打开（已做公式注入转义）',
    extension: 'csv',
    contentType: 'text/csv',
  },
  {
    value: 'markdown',
    label: 'Markdown',
    description: '按分区排版的文档，适合阅读与归档',
    extension: 'markdown',
    contentType: 'text/markdown',
  },
]

/** 按格式取导出选项，未知格式回退为 JSON */
export function resolveExportOption(format: ProjectExportFormat): ProjectExportOption {
  return PROJECT_EXPORT_OPTIONS.find((option) => option.value === format) ?? PROJECT_EXPORT_OPTIONS[0]
}

/**
 * 下载项目数据导出文件。http.download 只支持路径参数，
 * 因此 format 直接拼在查询串上，避免参数被丢弃。
 */
export function downloadProjectExport(
  projectId: number,
  format: ProjectExportFormat,
): Promise<ArrayBuffer> {
  return http.download(`/v1/projects/${projectId}/export?format=${format}`)
}
