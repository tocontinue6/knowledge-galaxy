import axios from 'axios'
import type { AxiosError, AxiosProgressEvent, AxiosRequestConfig } from 'axios'
import type { ApiErrorShape, ApiResponse } from '@/types/api'
import { useSessionStore } from '@/stores/session'
import { isMockEnabled, requestMock } from '@/mocks'
import { ApiError, isApiError } from './error'

/** 接口前缀：开发环境由 Vite 代理转发到 http://localhost:8080 */
export const API_BASE_URL = import.meta.env.VITE_API_BASE || '/api'

/** 会话失效事件名，页面/守卫可监听做额外清理 */
export const SESSION_EXPIRED_EVENT = 'session-expired'

const REQUEST_TIMEOUT_MS = 30000
const LOGIN_PATH = '/auth/login'

/** 模块级标志位：一次会话过期只派发一次事件、只跳转一次 */
let sessionExpiredDispatched = false

export interface RequestConfig {
  params?: Record<string, unknown>
  data?: unknown
  timeout?: number
  signal?: AbortSignal
  headers?: Record<string, string>
  /** 上传进度回调，percent 取值 0-100，仅上传接口使用 */
  onUploadProgress?: (percent: number) => void
}

const instance = axios.create({
  baseURL: API_BASE_URL,
  timeout: REQUEST_TIMEOUT_MS,
})

// 请求拦截：统一注入令牌，业务代码不再关心鉴权头
instance.interceptors.request.use((config) => {
  const session = useSessionStore()
  if (session.token) {
    config.headers.set('Authorization', `Bearer ${session.token}`)
    // 新令牌生效后重置标志位，保证下一次过期仍能提示一次
    sessionExpiredDispatched = false
  }
  return config
})

/** 唯一请求入口：Mock 与真实接口在此分流，响应体统一拆包 */
async function request<T>(method: string, url: string, config: RequestConfig = {}): Promise<T> {
  if (isMockEnabled) {
    // Mock 环境没有真实传输过程，用定时器模拟进度，保证上传弹窗表现一致
    const stopProgress = config.onUploadProgress ? simulateUploadProgress(config.onUploadProgress) : null
    try {
      const mockResponse = await requestMock<T>({
        method,
        url,
        params: config.params,
        data: config.data,
      })
      config.onUploadProgress?.(100)
      return unwrap<T>(mockResponse, 200)
    } finally {
      stopProgress?.()
    }
  }

  const axiosConfig: AxiosRequestConfig = {
    method,
    url,
    params: config.params,
    data: config.data,
    timeout: config.timeout,
    signal: config.signal,
    headers: config.headers,
    onUploadProgress: config.onUploadProgress
      ? (event: AxiosProgressEvent) => config.onUploadProgress?.(toPercent(event))
      : undefined,
  }

  try {
    const response = await instance.request<ApiResponse<T>>(axiosConfig)
    return unwrap<T>(response.data, response.status)
  } catch (error) {
    throw normalizeError(error)
  }
}

/**
 * 二进制下载：与 JSON 请求共用同一实例，因此同样自动注入令牌。
 * 失败响应体仍是统一 JSON，这里按 ArrayBuffer 接收后再解码，保证错误可读。
 */
async function downloadFile(path: string, config: RequestConfig = {}): Promise<ArrayBuffer> {
  if (isMockEnabled) {
    // Mock 层不提供真实文件流，返回空缓冲区，由阅读器降级为提示文案
    return new ArrayBuffer(0)
  }

  try {
    const response = await instance.request<ArrayBuffer>({
      method: 'GET',
      url: path,
      responseType: 'arraybuffer',
      timeout: config.timeout,
      signal: config.signal,
      headers: config.headers,
    })
    return response.data
  } catch (error) {
    throw await normalizeDownloadError(error)
  }
}

/** 下载失败归一：被拒绝的响应体是二进制，需先解析成统一错误结构 */
async function normalizeDownloadError(error: unknown): Promise<ApiError> {
  if (isApiError(error)) {
    return error
  }
  if (!axios.isAxiosError(error)) {
    return new ApiError({ code: 0, message: '文件下载失败', status: 0, traceId: '', data: null })
  }

  const axiosError: AxiosError<ArrayBuffer> = error
  const response = axiosError.response
  const body = parseErrorBody(response?.data)
  const apiError = new ApiError({
    code: body?.code ?? response?.status ?? 0,
    message: body?.message || resolveTransportMessage(axiosError),
    status: response?.status ?? 0,
    traceId: body?.traceId ?? '',
    data: body?.data ?? null,
  })
  handleSessionExpired(apiError)
  return apiError
}

/** 把被拒绝的二进制响应体解码为统一错误结构，非 JSON 内容返回 null */
function parseErrorBody(data: ArrayBuffer | undefined): ApiErrorShape | null {
  if (!(data instanceof ArrayBuffer) || data.byteLength === 0) {
    return null
  }
  try {
    const parsed: unknown = JSON.parse(new TextDecoder('utf-8').decode(data))
    if (typeof parsed !== 'object' || parsed === null) {
      return null
    }
    const candidate = parsed as Partial<ApiErrorShape>
    if (typeof candidate.code !== 'number') {
      return null
    }
    return {
      code: candidate.code,
      message: typeof candidate.message === 'string' ? candidate.message : '请求失败',
      traceId: typeof candidate.traceId === 'string' ? candidate.traceId : '',
      data: candidate.data ?? null,
    }
  } catch {
    return null
  }
}

/** 拆包：code === 200 返回 data，其余一律抛 ApiError */
function unwrap<T>(body: ApiResponse<T>, status: number): T {
  if (body && body.code === 200) {
    return body.data
  }
  const error = new ApiError({
    code: body?.code ?? status,
    message: body?.message || '请求失败',
    status,
    traceId: body?.traceId ?? '',
    data: body?.data ?? null,
  })
  handleSessionExpired(error)
  throw error
}

/** 把 axios 异常归一为 ApiError，并统一处理 401 */
function normalizeError(error: unknown): ApiError {
  if (isApiError(error)) {
    return error
  }
  if (axios.isAxiosError(error)) {
    const axiosError: AxiosError<ApiResponse<unknown>> = error
    const response = axiosError.response
    const body = response?.data
    const apiError = new ApiError({
      code: body?.code ?? response?.status ?? 0,
      message: body?.message || resolveTransportMessage(axiosError),
      status: response?.status ?? 0,
      traceId: body?.traceId ?? '',
      data: body?.data ?? null,
    })
    handleSessionExpired(apiError)
    return apiError
  }
  return new ApiError({ code: 0, message: '请求发送失败', status: 0, traceId: '', data: null })
}

/** 会话失效：清令牌 + 派发一次事件 + 带 redirect 跳登录 */
function handleSessionExpired(error: ApiError): void {
  if (!error.isSessionExpired) {
    return
  }
  useSessionStore().clearSession()
  if (sessionExpiredDispatched) {
    return
  }
  sessionExpiredDispatched = true
  window.dispatchEvent(new CustomEvent(SESSION_EXPIRED_EVENT))
  const currentPath = `${window.location.pathname}${window.location.search}`
  if (window.location.pathname !== LOGIN_PATH) {
    window.location.replace(`${LOGIN_PATH}?redirect=${encodeURIComponent(currentPath)}`)
  }
}

function resolveTransportMessage(error: AxiosError): string {
  if (error.code === 'ECONNABORTED') {
    return '请求超时，请稍后重试'
  }
  if (error.code === 'ERR_CANCELED') {
    return '请求已取消'
  }
  return '网络异常，请检查网络连接'
}

/** 上传进度换算：总量未知时返回 0，避免出现 NaN */
function toPercent(event: AxiosProgressEvent): number {
  const total = event.total ?? 0
  if (!total) {
    return 0
  }
  return Math.min(Math.round((event.loaded / total) * 100), 100)
}

/** Mock 环境模拟上传进度：按固定步长推进到 90%，请求成功后由调用方补齐 100% */
function simulateUploadProgress(onProgress: (percent: number) => void): () => void {
  let percent = 0
  const timer = window.setInterval(() => {
    percent = Math.min(percent + 15, 90)
    onProgress(percent)
  }, 100)
  return () => window.clearInterval(timer)
}

/** 业务层唯一可用的请求对象，禁止在业务代码里直接使用 axios */
export const http = {
  get<T>(url: string, params?: Record<string, unknown>, config: RequestConfig = {}): Promise<T> {
    return request<T>('GET', url, { ...config, params })
  },
  post<T>(url: string, data?: unknown, config: RequestConfig = {}): Promise<T> {
    return request<T>('POST', url, { ...config, data })
  },
  put<T>(url: string, data?: unknown, config: RequestConfig = {}): Promise<T> {
    return request<T>('PUT', url, { ...config, data })
  },
  delete<T>(url: string, params?: Record<string, unknown>, config: RequestConfig = {}): Promise<T> {
    return request<T>('DELETE', url, { ...config, params })
  },
  upload<T>(url: string, formData: FormData, config: RequestConfig = {}): Promise<T> {
    return request<T>('POST', url, { ...config, data: formData })
  },
  download(path: string, config: RequestConfig = {}): Promise<ArrayBuffer> {
    return downloadFile(path, config)
  },
}
