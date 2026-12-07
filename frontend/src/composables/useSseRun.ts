import { onBeforeUnmount, ref } from 'vue'
import { openSseStream } from '@/request/sse'
import type { AgentStreamEvent, SseHandle } from '@/request/sse'
import { useSessionStore } from '@/stores/session'

/**
 * Agent 运行事件订阅：负责拼接正文、记录阶段与错误，并在组件卸载时自动中止。
 * 切片 9 的对话页直接复用它，避免页面层手写 SSE 解析。
 */
export function useSseRun() {
  const session = useSessionStore()
  const content = ref('')
  const stage = ref('')
  const running = ref(false)
  const errorMessage = ref('')
  let handle: SseHandle | null = null

  function start(runId: string): void {
    stop()
    content.value = ''
    errorMessage.value = ''
    running.value = true
    handle = openSseStream({
      path: `/agent/runs/${runId}/events`,
      token: session.token,
      onEvent: handleEvent,
      onError: (error) => {
        errorMessage.value = error.message
        running.value = false
      },
      onClose: () => {
        running.value = false
      },
    })
  }

  function handleEvent(event: AgentStreamEvent): void {
    switch (event.event) {
      case 'run_started':
        running.value = true
        break
      case 'agent_status':
        stage.value = event.data.label
        break
      case 'content_delta':
        content.value += event.data.delta
        break
      case 'run_completed':
        running.value = false
        break
      case 'run_failed':
        errorMessage.value = event.data.message
        running.value = false
        break
      default:
        break
    }
  }

  function stop(): void {
    handle?.abort()
    handle = null
    running.value = false
  }

  onBeforeUnmount(stop)

  return { content, stage, running, errorMessage, start, stop }
}
