import { createTraceId } from '@/utils/format'

/** 业务错误码，与 MVP_PLAN §3.2 契约一致 */
export const ResultCode = {
  OK: 200,
  PARAM_INVALID: 40000,
  PARAM_VALIDATION_FAILED: 40001,
  AUTH_REQUIRED: 40100,
  AUTH_INVALID_CREDENTIALS: 40101,
  AUTH_TOKEN_EXPIRED: 40102,
  FORBIDDEN: 40300,
  ACCOUNT_DISABLED: 40301,
  NOT_FOUND: 40400,
  STATE_CONFLICT: 40900,
  VERSION_CONFLICT: 40901,
  ZOTERO_IMPORT_RUNNING: 40910,
  BUSINESS_RULE_VIOLATION: 42200,
  ZOTERO_NOT_CONNECTED: 42220,
  ZOTERO_AUTH_FAILED: 42221,
  ZOTERO_PERMISSION_DENIED: 42222,
  OAUTH2_AUTH_FAILED: 42223,
  RATE_LIMITED: 42900,
  ZOTERO_RATE_LIMITED: 42910,
  INTERNAL_ERROR: 50000,
  MODEL_CALL_FAILED: 50001,
  FILE_PROCESS_FAILED: 50002,
  AGENT_RUN_FAILED: 50003,
  ZOTERO_API_ERROR: 50004,
} as const

/** 触发会话失效的错误码 */
const SESSION_EXPIRED_CODES: readonly number[] = [ResultCode.AUTH_REQUIRED, ResultCode.AUTH_TOKEN_EXPIRED]

/** ApiError 构造参数，与 ApiErrorShape 契约同构并补充 HTTP 状态 */
export interface ApiErrorInit {
  code: number
  message: string
  status: number
  traceId: string
  data: unknown
}

/** 统一的接口错误：请求层拆分响应体后抛出，业务层只捕获它 */
export class ApiError extends Error {
  readonly code: number
  readonly status: number
  readonly traceId: string
  readonly data: unknown

  constructor(init: ApiErrorInit) {
    super(init.message)
    this.name = 'ApiError'
    this.code = init.code
    this.status = init.status
    this.traceId = init.traceId
    this.data = init.data
  }

  /** 是否为会话失效（未携带令牌或令牌过期） */
  get isSessionExpired(): boolean {
    // 登录凭据错误与账号禁用不是会话失效，避免在登录页误触发跳转
    if (
      this.code === ResultCode.AUTH_INVALID_CREDENTIALS ||
      this.code === ResultCode.ACCOUNT_DISABLED
    ) {
      return false
    }
    return this.status === 401 || SESSION_EXPIRED_CODES.includes(this.code)
  }
}

/** 判断未知异常是否为 ApiError */
export function isApiError(value: unknown): value is ApiError {
  return value instanceof ApiError
}

/** 以与后端一致的方式抛出错误，Mock 层模拟失败场景时统一使用 */
export function raiseApiError(code: number, message: string, status: number): never {
  throw new ApiError({ code, message, status, traceId: createTraceId(), data: null })
}
