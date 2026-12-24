import { useRouter } from 'vue-router'
import { useSessionStore } from '@/stores/session'
import { useStartupStore } from '@/stores/startup'

function normalizeRedirect(raw: string): string {
  if (!raw.startsWith('/') || raw.startsWith('//')) {
    return '/dashboard'
  }
  if (raw.startsWith('/auth') || raw.startsWith('/startup')) {
    return '/dashboard'
  }
  return raw
}

/**
 * 登录 / 注册 / 第三方回调后的统一启动决策：
 * 1. 读取服务端启动偏好（本地缓存兜底）；
 * 2. 首次登录（onboardingCompleted=false）进入完整产品介绍，不可跳过；
 * 3. 减少动态效果时直接进入工作台；
 * 4. AUTO_FAST 直接进入；SHOW_INTRO 播放产品介绍（可跳过）；
 * 5. ASK_EACH_TIME 进入轻量选择界面，由用户决定快速进入或观看介绍。
 */
export function useStartupFlow() {
  const router = useRouter()
  const session = useSessionStore()
  const startup = useStartupStore()

  async function goIntro(redirect: string, onboarding: boolean): Promise<void> {
    await router.replace({
      path: '/startup',
      query: {
        next: normalizeRedirect(redirect),
        mode: 'full',
        ...(onboarding ? { onboarding: '1' } : {}),
      },
    })
  }

  async function continueAfterAuth(
    redirect = '/dashboard',
    options: { firstTime?: boolean } = {},
  ): Promise<void> {
    const target = normalizeRedirect(redirect)
    const userId = session.user?.id ?? null
    await startup.syncFromServer(userId)

    if (startup.shouldReduceMotion) {
      await router.replace(target)
      return
    }
    if (options.firstTime || !startup.onboardingCompleted) {
      await goIntro(target, true)
      return
    }
    if (startup.startupMode === 'AUTO_FAST') {
      await router.replace(target)
      return
    }
    if (startup.startupMode === 'ASK_EACH_TIME') {
      await router.replace({
        path: '/startup',
        query: { next: target, mode: 'ask' },
      })
      return
    }
    await goIntro(target, false)
  }

  return { continueAfterAuth }
}
