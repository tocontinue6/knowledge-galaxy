import { http } from '@/request/http'
import type {
  AuthProviders,
  AuthTokens,
  EmailCodeLoginPayload,
  LoginIdentitiesResult,
  LoginPayload,
  OAuth2AuthorizeResult,
  OAuth2Provider,
  RegisterPayload,
  UserProfile,
} from '@/types/auth'
import type { ZoteroAuthorizeResult } from '@/types/zotero'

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

/** 发起「使用 Zotero 登录」：返回 Zotero 授权页地址 */
export function authorizeZoteroLogin(): Promise<ZoteroAuthorizeResult> {
  return http.get<ZoteroAuthorizeResult>('/v1/auth/zotero/authorize')
}

/** Zotero 登录回调后：一次性 code 换取 ResearchOS 令牌 */
export function exchangeZoteroLoginCode(code: string): Promise<AuthTokens> {
  return http.post<AuthTokens>('/v1/auth/zotero/exchange', { code })
}

/** 登录方式可用性（邮箱验证码 / Zotero / Google / GitHub 是否可用） */
export function fetchAuthProviders(): Promise<AuthProviders> {
  return http.get<AuthProviders>('/v1/auth/providers')
}

/** 申请邮箱登录验证码；开发环境可能返回 debugCode 便于联调 */
export function sendEmailLoginCode(email: string): Promise<{
  message: string
  debugCode: string | null
}> {
  return http.post<{ message: string; debugCode: string | null }>('/v1/auth/email-code/send', {
    email,
  })
}

/** 邮箱验证码登录（未注册邮箱自动建号） */
export function loginWithEmailCode(payload: EmailCodeLoginPayload): Promise<AuthTokens> {
  return http.post<AuthTokens>('/v1/auth/email-code/login', payload)
}

/** 发起第三方 OAuth2 登录（Google / GitHub）：返回授权页地址 */
export function authorizeOAuthLogin(provider: OAuth2Provider): Promise<OAuth2AuthorizeResult> {
  return http.get<OAuth2AuthorizeResult>(`/v1/auth/oauth/${provider}/authorize`)
}

/** 发起绑定第三方 OAuth2 登录身份 */
export function authorizeOAuthBind(provider: OAuth2Provider): Promise<OAuth2AuthorizeResult> {
  return http.post<OAuth2AuthorizeResult>(`/v1/auth/oauth/${provider}/bind`)
}

/** 第三方登录回调后：一次性 code 换取 ResearchOS 令牌 */
export function exchangeOAuthLoginCode(code: string): Promise<AuthTokens> {
  return http.post<AuthTokens>('/v1/auth/oauth/exchange', { code })
}

/** 当前用户全部第三方登录身份（Zotero / Google / GitHub） */
export function fetchLoginIdentities(): Promise<LoginIdentitiesResult> {
  return http.get<LoginIdentitiesResult>('/v1/auth/identities')
}

/** 解绑指定第三方登录身份（需保留至少一种登录方式） */
export function unbindLoginIdentity(provider: string): Promise<null> {
  return http.delete<null>(`/v1/auth/identities/${provider}`)
}
