/** 统一响应体，与后端 Result<T> 契约一致（MVP_PLAN §3.1） */
export interface ApiResponse<T> {
  code: number
  message: string
  data: T
  traceId: string
}

/** 分页数据体，与后端 PageResult<T> 契约一致，pageNum 从 1 开始 */
export interface PageResult<T> {
  records: T[]
  total: number
  pageNum: number
  pageSize: number
}

/** 错误响应体，与后端 GlobalExceptionHandler 输出一致 */
export interface ApiErrorShape {
  code: number
  message: string
  traceId: string
  data: unknown
}
