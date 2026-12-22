/** 用户角色，与后端 sys_user.role_code 一致（MVP 仅两类角色） */
export type UserRole = 'USER' | 'ADMIN'

/** 账号状态，与后端 sys_user.status 一致 */
export type UserStatus = 'ACTIVE' | 'DISABLED'

/** 用户资料，与 GET /v1/users/me 的 data 结构一致 */
export interface UserProfile {
  id: number
  /** 第三方登录自动创建的账号可能尚无邮箱，补设后才有值 */
  email: string | null
  displayName: string
  role: UserRole
  status: UserStatus
  /** 导师身份是否已认证 */
  mentorVerified?: boolean
  researchField?: string | null
  researchInterests?: string | null
  bio?: string | null
  profilePublic?: boolean
}

/** 个人科研档案更新请求 */
export interface ProfileUpdatePayload {
  displayName?: string
  researchField?: string | null
  researchInterests?: string | null
  bio?: string | null
  profilePublic?: boolean
}

/** 认证接口返回体：登录、注册、续期三者同构 */
export interface AuthTokens {
  accessToken: string
  refreshToken: string
  expiresIn: number
  user: UserProfile
}

/** 登录请求体 */
export interface LoginPayload {
  email: string
  password: string
}

/** 注册请求体 */
export interface RegisterPayload {
  email: string
  password: string
  displayName: string
}

/** 邮箱验证码登录请求体 */
export interface EmailCodeLoginPayload {
  email: string
  code: string
}

/** 登录方式可用性：第三方未配置时前端禁用对应入口 */
export interface AuthProviders {
  password: boolean
  emailCode: boolean
  zotero: boolean
  google: boolean
  github: boolean
}

/** 支持的 OAuth2 登录提供方 */
export type OAuth2Provider = 'google' | 'github'

/** 第三方 OAuth2 授权发起结果 */
export interface OAuth2AuthorizeResult {
  authorizeUrl: string
  state: string
}

/** 当前用户绑定的第三方登录身份 */
export interface LoginIdentity {
  id: number
  provider: string
  providerUserId: string
  providerUsername: string | null
  createdAt: string
}

/** 登录方式概览：第三方身份 + 邮箱/密码设置状态 */
export interface LoginIdentitiesResult {
  identities: LoginIdentity[]
  hasPassword: boolean
  hasEmail: boolean
}
