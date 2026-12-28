import { onBeforeUnmount, ref } from 'vue'
import { openSseStream } from '@/request/sse'
import type { AgentStreamEvent, SseHandle } from '@/request/sse'
import { useSessionStore } from '@/stores/session'
import type {
  AgentPlanView,
  AgentRunDetail,
  CitationItem,
  ClaimItem,
  EvidenceSummary,
  GlossaryHit,
  ToolCallView,
} from '@/types/assistant'

/**
 * 对话运行订阅：拼接增量正文、收集引用与工具调用，并在组件卸载时断开。
 * 服务端会重放本次 run 的全部事件，因此重连时重置状态即可恢复完整内容。
 */
export function useChatRun() {
  const session = useSessionStore()
  const runId = ref<number | null>(null)
  const messageId = ref<number | null>(null)
  const content = ref('')
  const stage = ref('')
  const stageKey = ref('')
  const running = ref(false)
  const errorMessage = ref('')
  /** 失败建议与是否可重试，配合 errorMessage 展示可读提示 */
  const errorSuggestion = ref('')
  const errorRetryable = ref(false)
  const citations = ref<CitationItem[]>([])
  const toolCalls = ref<ToolCallView[]>([])
  const glossaryHits = ref<GlossaryHit[]>([])
  /** 本次运行的工具计划（模型编排或规则兜底） */
  const plan = ref<AgentPlanView | null>(null)
  /** 证据融合摘要：四类证据计数、冲突信号与可选评估 */
  const evidence = ref<EvidenceSummary | null>(null)
  /** 结论依据：FACT / SYNTHESIS / INFERENCE / HYPOTHESIS */
  const claims = ref<ClaimItem[]>([])
  /** 本次运行的任务类型（仅记录，不改变主要交互） */
  const taskType = ref('')
  let handle: SseHandle | null = null

  function start(id: number): void {
    stop()
    runId.value = id
    messageId.value = null
    content.value = ''
    citations.value = []
    toolCalls.value = []
    glossaryHits.value = []
    plan.value = null
    evidence.value = null
    claims.value = []
    errorMessage.value = ''
    errorSuggestion.value = ''
    errorRetryable.value = false
    stage.value = ''
    stageKey.value = ''
    taskType.value = ''
    running.value = true
    handle = openSseStream({
      path: `/v1/agent/runs/${id}/events`,
      token: session.token,
      onEvent: handleEvent,
      onError: (error) => {
        errorMessage.value = error.message
        errorSuggestion.value = ''
        errorRetryable.value = false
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
        stageKey.value = event.data.stage
        stage.value = event.data.label
        break
      case 'task_classified':
        // 先只记录任务类型，不改变主要交互
        taskType.value = event.data.taskType
        break
      case 'plan_ready':
        plan.value = {
          planner: event.data.planner,
          degraded: event.data.degraded,
          steps: event.data.steps,
        }
        break
      case 'tool_started':
        upsertTool({
          toolCallId: String(event.data.toolCallId),
          toolName: event.data.toolName,
          status: 'RUNNING',
          durationMs: null,
          summary: null,
        })
        break
      case 'tool_completed':
        upsertTool({
          toolCallId: String(event.data.toolCallId),
          toolName: event.data.toolName,
          status: event.data.success ? 'COMPLETED' : 'FAILED',
          durationMs: event.data.durationMs,
          summary: event.data.summary ?? null,
        })
        break
      case 'content_delta':
        content.value += event.data.delta
        break
      case 'evidence_ready':
        evidence.value = {
          chunkCount: event.data.chunkCount,
          knowledgeCount: event.data.knowledgeCount,
          relationCount: event.data.relationCount,
          relationEvidenceCount: event.data.relationEvidenceCount,
          truncated: event.data.truncated,
          budgetExhausted: event.data.budgetExhausted,
          insufficient: event.data.insufficient,
          conflicts: event.data.conflicts,
          relations: event.data.relations,
          assessment: event.data.assessment ?? null,
        }
        break
      case 'answer_claims':
        claims.value = event.data.claims.map((claim) => ({
          text: claim.text,
          kind:
            claim.kind === 'FACT' || claim.kind === 'INFERENCE' || claim.kind === 'HYPOTHESIS'
              ? claim.kind
              : 'SYNTHESIS',
          evidenceRefs: claim.evidenceRefs ?? [],
          downgraded: claim.downgraded,
        }))
        break
      case 'citation':
        citations.value = [
          ...citations.value,
          {
            id: Number(event.data.citationId),
            paperId: Number(event.data.paperId),
            paperTitle: event.data.paperTitle,
            chunkId: null,
            pageNumber: event.data.pageNumber,
            paragraphIndex: event.data.paragraphIndex ?? null,
            evidenceText: event.data.evidenceText,
            score: event.data.score,
            relationId: event.data.relationId ? Number(event.data.relationId) : null,
            evidenceType: event.data.evidenceType ?? 'CHUNK',
          },
        ]
        break
      case 'glossary_restated':
        glossaryHits.value = event.data.terms ?? []
        break
      case 'run_completed':
        running.value = false
        messageId.value = Number(event.data.messageId)
        handle = null
        break
      case 'run_failed':
        errorMessage.value = event.data.message
        errorSuggestion.value = event.data.suggestion ?? ''
        errorRetryable.value = event.data.retryable
        running.value = false
        break
      default:
        break
    }
  }

  function upsertTool(tool: ToolCallView): void {
    const index = toolCalls.value.findIndex((item) => item.toolCallId === tool.toolCallId)
    if (index >= 0) {
      toolCalls.value = toolCalls.value.map((item, i) => (i === index ? tool : item))
      return
    }
    toolCalls.value = [...toolCalls.value, tool]
  }

  /** 用运行详情恢复状态（断线重连或查看历史回答） */
  function hydrate(detail: AgentRunDetail): void {
    stop()
    runId.value = detail.runId
    messageId.value = detail.messageId
    content.value = detail.content ?? ''
    citations.value = detail.citations ?? []
    toolCalls.value = (detail.toolCalls ?? []).map((call) => ({
      toolCallId: String(call.id),
      toolName: call.toolName,
      status: normalizeStatus(call.status),
      durationMs: call.durationMs,
      summary: null,
    }))
    stageKey.value = detail.currentStage ?? ''
    stage.value = statusLabel(detail.status)
    glossaryHits.value = detail.glossaryHits ?? []
    plan.value = detail.plan ?? null
    evidence.value = detail.evidence ?? null
    claims.value = detail.claims ?? []
    const error = splitError(detail.errorMessage)
    errorMessage.value = error.message
    errorSuggestion.value = error.suggestion
    errorRetryable.value = false
    running.value = false
  }

  function stop(): void {
    handle?.abort()
    handle = null
    running.value = false
  }

  /** 清空当前运行状态（切换会话或没有运行记录时调用） */
  function reset(): void {
    stop()
    runId.value = null
    messageId.value = null
    content.value = ''
    citations.value = []
    toolCalls.value = []
    glossaryHits.value = []
    plan.value = null
    evidence.value = null
    claims.value = []
    stage.value = ''
    stageKey.value = ''
    taskType.value = ''
    errorMessage.value = ''
    errorSuggestion.value = ''
    errorRetryable.value = false
  }

  /** 运行详情把建议与文案拼在 errorMessage 中，这里拆开便于分区展示 */
  function splitError(text: string | null): { message: string; suggestion: string } {
    if (!text) {
      return { message: '', suggestion: '' }
    }
    const marker = '；建议：'
    const index = text.indexOf(marker)
    if (index < 0) {
      return { message: text, suggestion: '' }
    }
    return {
      message: text.slice(0, index),
      suggestion: text.slice(index + marker.length),
    }
  }

  function normalizeStatus(status: string): ToolCallView['status'] {
    if (status === 'RUNNING' || status === 'FAILED' || status === 'WAITING_CONFIRMATION') {
      return status
    }
    return 'COMPLETED'
  }

  function statusLabel(status: string): string {
    switch (status) {
      case 'PENDING':
        return '排队中'
      case 'RUNNING':
        return '执行中'
      case 'WAITING_USER_CONFIRMATION':
        return '等待确认'
      case 'CANCELLED':
        return '已取消'
      case 'FAILED':
        return '执行失败'
      default:
        return '已完成'
    }
  }

  onBeforeUnmount(stop)

  return {
    runId,
    messageId,
    content,
    stage,
    stageKey,
    running,
    errorMessage,
    errorSuggestion,
    errorRetryable,
    citations,
    toolCalls,
    glossaryHits,
    plan,
    evidence,
    claims,
    taskType,
    start,
    hydrate,
    stop,
    reset,
  }
}
