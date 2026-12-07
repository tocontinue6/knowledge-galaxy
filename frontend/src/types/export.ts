/** 项目导出格式，与后端 GET /projects/{id}/export?format= 取值一致 */
export type ProjectExportFormat = 'json' | 'csv' | 'markdown'

/** 导出格式选项，界面文案集中维护，避免页面内散写 */
export interface ProjectExportOption {
  value: ProjectExportFormat
  label: string
  description: string
  /** 下载文件的扩展名，与后端 Content-Disposition 保持一致 */
  extension: string
  contentType: string
}
