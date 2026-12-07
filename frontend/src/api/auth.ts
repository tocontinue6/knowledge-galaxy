import { http } from '@/request/http'
import type { AuthTokens, LoginPayload, RegisterPayload, UserProfile } from '@/types/auth'

/** 认证接口前缀，http 已带 /api 基址，这里只写版本段 */
const AUTH_BASE = '/v1/auth'

/** 邮箱密码登录 */
export function login(payload: LoginPayload): Promise<AuthTokens> {
  return http.post<AuthTokens>(`${AUTH_BASE}/login`, payload)
}

/** 注册：成功后直接返回令牌，前端无需二次登录 */
export function register(payload: RegisterPayload): Promise<AuthTokens> {
  return http.post<AuthTokens>(`${AUTH_BASE}/register`, payload)
}

/** 用刷新令牌换新令牌（后端一次性轮换，旧刷新令牌立即失效） */
export function refresh(refreshToken: string): Promise<AuthTokens> {
  return http.post<AuthTokens>(`${AUTH_BASE}/refresh`, { refreshToken })
}

/** 登出：服务端拉黑当前访问令牌并删除刷新令牌，data 为 null */
export function logout(refreshToken: string): Promise<null> {
  return http.post<null>(`${AUTH_BASE}/logout`, { refreshToken })
}

/** 当前登录用户资料 */
export function fetchMe(): Promise<UserProfile> {
  return http.get<UserProfile>('/v1/users/me')
}

/** 申请找回密码验证码；开发环境可能返回 debugCode 便于联调 */
export function requestPasswordReset(email: string): Promise<{
  message: string
  debugCode: string | null
}> {
  return http.post<{ message: string; debugCode: string | null }>('/v1/auth/password/forgot', {
    email,
  })
}

/** 使用验证码重置密码 */
export function resetPassword(payload: {
  email: string
  code: string
  newPassword: string
}): Promise<null> {
  return http.post<null>('/v1/auth/password/reset', payload)
}
