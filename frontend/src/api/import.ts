import { http } from '@/request/http'

/** 批量导入类型 */
export type BatchImportType = 'PAPER' | 'REFERENCE' | 'ACHIEVEMENT'

/** 单行回执 */
export interface BatchImportRowResult {
  rowNumber: number
  status: 'SUCCESS' | 'DUPLICATE' | 'INVALID'
  message: string
  targetId: number | null
}

/** 批量导入汇总 */
export interface BatchImportResult {
  type: BatchImportType
  total: number
  success: number
  duplicate: number
  invalid: number
  rows: BatchImportRowResult[]
}

/** 批量导入请求：content 为 CSV / JSON 文本 */
export function importBatch(payload: {
  type: BatchImportType
  format: 'CSV' | 'JSON'
  projectId: number
  content: string
}): Promise<BatchImportResult> {
  return http.post<BatchImportResult>('/v1/import/batch', payload)
}
