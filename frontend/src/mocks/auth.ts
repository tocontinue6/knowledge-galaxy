import { ApiError, ResultCode } from '@/request/error'
import type { AuthTokens, LoginPayload, RegisterPayload, UserProfile } from '@/types/auth'
import { createTraceId } from '@/utils/format'

/** Mock 用户：在契约结构上仅多一个明文密码字段，不对外暴露 */
interface MockUser extends UserProfile {
  password: string
}

const DEMO_EMAIL = 'demo@research.local'
const DEMO_PASSWORD = 'Demo@123456'
const PASSWORD_MIN_LENGTH = 8
const ACCESS_EXPIRES_IN_SECONDS = 30 * 60
const REFRESH_TTL_MS = 7 * 24 * 60 * 60 * 1000

let users: MockUser[] = createInitialUsers()
/** 刷新令牌到会话的映射，模拟后端 Redis 中的 refresh 记录 */
let refreshStore: Record<string, { userId: number; expiresAt: number }> = {}
/** Mock 层拿不到请求头，按单标签页只保留一条当前会话 */
let currentUserId: number | null = null
let userSeq = 100

function createInitialUsers(): MockUser[] {
  return [
    {
      id: 1,
      email: 'admin@research.local',
      password: 'Admin@123456',
      displayName: '系统管理员',
      role: 'ADMIN',
      status: 'ACTIVE',
    },
    {
      id: 2,
      email: DEMO_EMAIL,
      password: DEMO_PASSWORD,
      displayName: '演示用户',
      role: 'USER',
      status: 'ACTIVE',
    },
  ]
}

/** 与后端一致的错误抛出方式，交给 http 层的调用方捕获 */
function raiseError(code: number, message: string, status: number): never {
  throw new ApiError({ code, message, status, traceId: createTraceId(), data: null })
}

function randomToken(prefix: string): string {
  return `${prefix}-${createTraceId()}${createTraceId()}`
}

function toProfile(user: MockUser): UserProfile {
  return {
    id: user.id,
    email: user.email,
    displayName: user.displayName,
    role: user.role,
    status: user.status,
  }
}

/** 签发令牌：刷新令牌一次性轮换由调用方保证 */
function issueTokens(user: MockUser): AuthTokens {
  const refreshToken = randomToken('mock-refresh')
  refreshStore[refreshToken] = { userId: user.id, expiresAt: Date.now() + REFRESH_TTL_MS }
  currentUserId = user.id
  return {
    accessToken: randomToken('mock-access'),
    refreshToken,
    expiresIn: ACCESS_EXPIRES_IN_SECONDS,
    user: toProfile(user),
  }
}

/** 登录：邮箱不存在或密码错误统一返回 40101 */
export function loginMock(data: unknown): AuthTokens {
  const payload = (data ?? {}) as Partial<LoginPayload>
  const email = (payload.email ?? '').trim().toLowerCase()
  const password = payload.password ?? ''
  if (!email || !password) {
    raiseError(ResultCode.PARAM_VALIDATION_FAILED, '邮箱和密码不能为空', 400)
  }
  const user = users.find((item) => (item.email ?? '').toLowerCase() === email)
  if (!user || user.password !== password) {
    raiseError(ResultCode.AUTH_INVALID_CREDENTIALS, '邮箱或密码错误', 401)
  }
  if (user.status === 'DISABLED') {
    raiseError(ResultCode.ACCOUNT_DISABLED, '账号已被禁用', 403)
  }
  return issueTokens(user)
}

/** 注册：邮箱唯一，成功后直接返回令牌 */
export function registerMock(data: unknown): AuthTokens {
  const payload = (data ?? {}) as Partial<RegisterPayload>
  const email = (payload.email ?? '').trim()
  const password = payload.password ?? ''
  const displayName = (payload.displayName ?? '').trim()
  if (!email || !password || !displayName) {
    raiseError(ResultCode.PARAM_VALIDATION_FAILED, '邮箱、显示名与密码不能为空', 400)
  }
  if (password.length < PASSWORD_MIN_LENGTH) {
    raiseError(ResultCode.PARAM_VALIDATION_FAILED, `密码至少 ${PASSWORD_MIN_LENGTH} 位`, 400)
  }
  if (users.some((item) => (item.email ?? '').toLowerCase() === email.toLowerCase())) {
    raiseError(ResultCode.STATE_CONFLICT, '该邮箱已注册', 409)
  }
  userSeq += 1
  const user: MockUser = {
    id: userSeq,
    email,
    password,
    displayName,
    role: 'USER',
    status: 'ACTIVE',
  }
  users.push(user)
  return issueTokens(user)
}

/** 续期：旧刷新令牌立即作废，过期或不存在返回 40102 */
export function refreshMock(data: unknown): AuthTokens {
  const payload = (data ?? {}) as { refreshToken?: string }
  const refreshToken = payload.refreshToken ?? ''
  const record = refreshStore[refreshToken]
  if (!record || record.expiresAt <= Date.now()) {
    delete refreshStore[refreshToken]
    raiseError(ResultCode.AUTH_TOKEN_EXPIRED, '登录状态已过期，请重新登录', 401)
  }
  const user = users.find((item) => item.id === record.userId)
  if (!user) {
    raiseError(ResultCode.AUTH_REQUIRED, '登录状态无效，请重新登录', 401)
  }
  delete refreshStore[refreshToken]
  return issueTokens(user)
}

/** 登出：删除刷新令牌，返回 data 为 null */
export function logoutMock(data: unknown): null {
  const payload = (data ?? {}) as { refreshToken?: string }
  if (payload.refreshToken) {
    delete refreshStore[payload.refreshToken]
  }
  currentUserId = null
  return null
}

/** 当前登录用户资料 */
export function currentUserMock(): UserProfile {
  const user = users.find((item) => item.id === currentUserId)
  if (!user) {
    raiseError(ResultCode.AUTH_REQUIRED, '登录状态无效，请重新登录', 401)
  }
  return toProfile(user)
}

/** 重置认证相关 Mock 数据 */
export function resetAuthMock(): void {
  users = createInitialUsers()
  refreshStore = {}
  currentUserId = null
  userSeq = 100
}
