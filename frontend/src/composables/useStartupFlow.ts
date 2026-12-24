import { useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useSessionStore } from '@/stores/session'
import { useStartupStore } from '@/stores/startup'

function normalizeRedirect(raw: string): string {
  return raw.startsWith('/') && !raw.startsWith('//') ? raw : '/dashboard'
}

/**
 * 登录 / 注册 / 第三方回调后的统一启动决策：
 * 1. 首次登录或注册：进入完整品牌与六场景展示（可跳过）；
 * 2. 减少动态效果或已选择快速进入：直接进入工作台；
 * 3. 第二次及以后登录：询问「快速进入 / 观看产品介绍」。
 */
export function useStartupFlow() {
  const router = useRouter()
  const session = useSessionStore()
  const startup = useStartupStore()

  async function goIntro(redirect: string, mode: 'full' | 'standard'): Promise<void> {
    await router.replace({
      path: '/startup',
      query: { next: normalizeRedirect(redirect), mode },
    })
  }

  async function continueAfterAuth(
    redirect = '/dashboard',
    options: { firstTime?: boolean } = {},
  ): Promise<void> {
    const target = normalizeRedirect(redirect)
    const userId = session.user?.id ?? null
    startup.load(userId)

    if (startup.shouldReduceMotion) {
      await router.replace(target)
      return
    }
    if (options.firstTime || !startup.hasCompletedIntro) {
      await goIntro(target, 'full')
      return
    }
    if (startup.startupMode === 'fast') {
      await router.replace(target)
      return
    }

    try {
      await ElMessageBox.confirm(
        '下次可跳过品牌与产品展示，在工作台准备就绪后立即进入。\n\n你可以随时在设置中修改启动方式。',
        '要直接进入科研工作台吗？',
        {
          confirmButtonText: '快速进入',
          cancelButtonText: '观看产品介绍',
          distinguishCancelAndClose: true,
          customClass: 'startup-quick-dialog',
        },
      )
      startup.setMode('fast', userId)
      startup.markIntroCompleted(userId)
      await router.replace(target)
    } catch (action) {
      if (action === 'cancel') {
        await goIntro(target, startup.startupMode === 'full' ? 'full' : 'standard')
        return
      }
      // 关闭弹窗视为直接进入，不改写用户偏好
      await router.replace(target)
    }
  }

  return { continueAfterAuth }
}
