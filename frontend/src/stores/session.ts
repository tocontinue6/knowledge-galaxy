import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import * as authApi from '@/api/auth'
import type {
  AuthTokens,
  EmailCodeLoginPayload,
  LoginPayload,
  RegisterPayload,
  UserProfile,
  UserRole,
} from '@/types/auth'

const TOKEN_KEY = 'researchos.access-token'
const REFRESH_TOKEN_KEY = 'researchos.refresh-token'
const USER_KEY = 'researchos.current-user'

function readStorage(key: string): string {
  return sessionStorage.getItem(key) ?? ''
}

function parseUser(raw: string): UserProfile | null {
  if (!raw) {
    return null
  }
  try {
    return JSON.parse(raw) as UserProfile
  } catch {
    return null
  }
}

/**
 * 会话状态：令牌与用户资料按 MVP_PLAN §3.3 存放在 sessionStorage（标签页级）。
 * 对外只暴露只读计算属性，状态变更统一走本 store 的动作方法与 clearSession。
 */
export const useSessionStore = defineStore('session', () => {
  const accessTokenState = ref<string>(readStorage(TOKEN_KEY))
  const refreshTokenState = ref<string>(readStorage(REFRESH_TOKEN_KEY))
  const userState = ref<UserProfile | null>(parseUser(readStorage(USER_KEY)))

  /** 访问令牌，请求层据此注入 Authorization 头 */
  const token = computed(() => accessTokenState.value)
  const refreshToken = computed(() => refreshTokenState.value)
  const user = computed(() => userState.value)
  const role = computed<UserRole | null>(() => userState.value?.role ?? null)
  const isAuthenticated = computed(() => accessTokenState.value.length > 0)

  /** 写入令牌与用户资料，登录、注册、续期三处共用 */
  function applyAuthTokens(payload: AuthTokens): void {
    accessTokenState.value = payload.accessToken
    refreshTokenState.value = payload.refreshToken
    userState.value = payload.user
    sessionStorage.setItem(TOKEN_KEY, payload.accessToken)
    sessionStorage.setItem(REFRESH_TOKEN_KEY, payload.refreshToken)
    sessionStorage.setItem(USER_KEY, JSON.stringify(payload.user))
  }

  /** 更新用户资料（续期后拉取 /users/me 同步角色与状态） */
  function applyUser(profile: UserProfile): void {
    userState.value = profile
    sessionStorage.setItem(USER_KEY, JSON.stringify(profile))
  }

  /** 清空本地会话状态，登出与续期失败时调用 */
  function clearSession(): void {
    accessTokenState.value = ''
    refreshTokenState.value = ''
    userState.value = null
    sessionStorage.removeItem(TOKEN_KEY)
    sessionStorage.removeItem(REFRESH_TOKEN_KEY)
    sessionStorage.removeItem(USER_KEY)
  }

  /** 登录：错误由调用方按 ApiError 展示 */
  async function login(payload: LoginPayload): Promise<void> {
    applyAuthTokens(await authApi.login(payload))
  }

  /** 注册：后端直接返回令牌，等价于自动登录 */
  async function register(payload: RegisterPayload): Promise<void> {
    applyAuthTokens(await authApi.register(payload))
  }

  /** Zotero 登录回调：用一次性 code 换取令牌并写入会话 */
  async function loginWithZotero(code: string): Promise<void> {
    applyAuthTokens(await authApi.exchangeZoteroLoginCode(code))
  }

  /** 邮箱验证码登录：验证通过后直接写入会话 */
  async function loginWithEmailCode(payload: EmailCodeLoginPayload): Promise<void> {
    applyAuthTokens(await authApi.loginWithEmailCode(payload))
  }

  /** Google / GitHub 登录回调：用一次性 code 换取令牌并写入会话 */
  async function loginWithOAuthCode(code: string): Promise<void> {
    applyAuthTokens(await authApi.exchangeOAuthLoginCode(code))
  }

  /** 登出：服务端失败也要清理本地状态，避免残留半登录态 */
  async function logout(): Promise<void> {
    const currentRefreshToken = refreshTokenState.value
    try {
      if (currentRefreshToken) {
        await authApi.logout(currentRefreshToken)
      }
    } catch {
      // 令牌已失效等场景忽略接口错误，本地状态必须清空
    } finally {
      clearSession()
    }
  }

  /**
   * 续期：用刷新令牌换新令牌，再拉一次 /users/me 校正用户资料。
   * 任一步失败即清空会话并返回 false，由路由守卫决定跳转。
   */
  async function restore(): Promise<boolean> {
    if (!refreshTokenState.value) {
      clearSession()
      return false
    }
    try {
      applyAuthTokens(await authApi.refresh(refreshTokenState.value))
      applyUser(await authApi.fetchMe())
      return true
    } catch {
      clearSession()
      return false
    }
  }

  return {
    token,
    refreshToken,
    user,
    role,
    isAuthenticated,
    login,
    register,
    loginWithZotero,
    loginWithEmailCode,
    loginWithOAuthCode,
    logout,
    restore,
    applyUser,
    clearSession,
  }
})
