import type { Router } from 'vue-router'
import { useSessionStore } from '@/stores/session'
import { isMockEnabled } from '@/mocks'

const APP_TITLE = 'AI Research OS'
const LOGIN_PATH = '/auth/login'
const HOME_PATH = '/dashboard'
const AUTH_PATH_PREFIX = '/auth'

/**
 * 全局守卫：
 * 1. Mock 模式没有真实鉴权链路，直接放行以便预览；
 * 2. 有刷新令牌但访问令牌缺失时先续期，失败即回登录页；
 * 3. 已登录用户不再停留在登录/注册页；
 * 4. 需要登录的页面无令牌时跳登录并带上 redirect。
 */
export function setupRouterGuards(router: Router): void {
  router.beforeEach(async (to) => {
    document.title = `${to.meta.title} · ${APP_TITLE}`

    if (isMockEnabled) {
      return true
    }

    const session = useSessionStore()

    if (!session.token && session.refreshToken && !to.meta.public) {
      const restored = await session.restore()
      if (!restored) {
        return { path: LOGIN_PATH, query: { redirect: to.fullPath } }
      }
    }

    if (session.isAuthenticated) {
      if (to.meta.requiresAdmin && session.role !== 'ADMIN') {
        return HOME_PATH
      }
      return to.path.startsWith(AUTH_PATH_PREFIX) ? HOME_PATH : true
    }

    if (to.meta.public) {
      return true
    }

    return { path: LOGIN_PATH, query: { redirect: to.fullPath } }
  })
}
