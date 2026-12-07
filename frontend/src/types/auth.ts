/** 用户角色，与后端 sys_user.role_code 一致（MVP 仅两类角色） */
export type UserRole = 'USER' | 'ADMIN'

/** 账号状态，与后端 sys_user.status 一致 */
export type UserStatus = 'ACTIVE' | 'DISABLED'

/** 用户资料，与 GET /v1/users/me 的 data 结构一致 */
export interface UserProfile {
  id: number
  email: string
  displayName: string
  role: UserRole
  status: UserStatus
  /** 导师身份是否已认证，决定能否创建科研小组 */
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
