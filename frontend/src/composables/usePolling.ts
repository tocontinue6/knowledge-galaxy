import { onBeforeUnmount, watch } from 'vue'
import type { Ref } from 'vue'

/**
 * 条件轮询：enabled 为真期间按固定间隔执行回调，条件转假或组件卸载时自动停止。
 * 任务中心的「运行中任务 3 秒刷新」统一走这里，避免各页面各写一份定时器。
 */
export function usePolling(
  enabled: Ref<boolean>,
  run: () => void | Promise<void>,
  intervalMs = 3000,
): void {
  let timer = 0

  function stop(): void {
    if (timer) {
      window.clearInterval(timer)
      timer = 0
    }
  }

  watch(
    enabled,
    (active) => {
      stop()
      if (active) {
        timer = window.setInterval(() => {
          void run()
        }, intervalMs)
      }
    },
    { immediate: true },
  )

  onBeforeUnmount(stop)
}
