import { API_BASE_URL } from './http'
import { ApiError, ResultCode } from './error'

/** 以下载荷与 MVP_PLAN §3.4 的 SSE 事件契约一一对应 */
export interface RunStartedPayload {
  runId: string
  agentType: string
}

export interface AgentStatusPayload {
  stage: string
  label: string
}

export interface ToolStartedPayload {
  toolCallId: string
  toolName: string
}

export interface ToolCompletedPayload {
  toolCallId: string
  toolName: string
  success: boolean
  durationMs: number
  /** 工具结果摘要：命中数、节点数、截断等标量指标 */
  summary?: Record<string, unknown>
}

export interface ContentDeltaPayload {
  delta: string
}

export interface CitationPayload {
  citationId: string
  paperId: string
  paperTitle: string
  pageNumber: number | null
  /** DOCX 引用返回段落序号；PDF 为 null */
  paragraphIndex?: number | null
  evidenceText: string
  score: number
  /** 关系引用时指向知识关系 */
  relationId?: string | null
  /** CHUNK=原文分块引用，RELATION=知识关系引用 */
  evidenceType?: 'CHUNK' | 'RELATION'
}

/** 工具计划：模型编排或规则兜底 */
export interface PlanReadyPayload {
  planner: string
  /** true 表示模型计划失败后回退规则计划 */
  degraded: boolean
  steps: Array<{
    index: number
    tool: string
    argsSummary: Record<string, unknown>
    reason: string
  }>
}

/** 任务分类：只暴露对前端有意义的分类信息，不含风险/确认等服务端策略字段 */
export interface TaskClassifiedPayload {
  taskType: string
  objective: string
  complexity: string
  source: string
  status: string
}

/** 证据充分性评估（v1） */
export interface EvidenceAssessmentPayload {
  status: 'SUFFICIENT' | 'PARTIAL' | 'INSUFFICIENT'
  evidenceCount: number
  originalChunkCount: number
  knowledgeCount: number
  relationCount: number
  relationEvidenceCount: number
  retrievalSucceeded: boolean
  citationAvailable: boolean
  conflictDetected: boolean
  budgetTruncated: boolean
  insufficientReasons: string[]
  missingEvidenceTypes: string[]
  assessmentVersion: string
}

/** 证据融合摘要：四类证据计数、冲突与截断标记 */
export interface EvidenceReadyPayload {
  chunkCount: number
  knowledgeCount: number
  relationCount: number
  relationEvidenceCount: number
  truncated: boolean
  budgetExhausted: boolean
  insufficient: boolean
  conflicts: Array<Record<string, unknown>>
  relations: Array<{
    relationId: number
    type: string
    label: string
    sourceId?: number | null
    targetId?: number | null
    sourceTitle: string
    targetTitle: string
    confidence: number
    judgmentType: string
    paperId: number | null
    pageNumber: number | null
  }>
  /** 证据评估（可选字段：旧事件无该字段时照常工作） */
  assessment?: EvidenceAssessmentPayload | null
}

/** 结论依据：每条实质结论的来源属性 */
export interface AnswerClaimsPayload {
  claims: Array<{
    text: string
    kind: string
    evidenceRefs: number[]
    downgraded: boolean
  }>
}

export interface RunUsage {
  promptTokens?: number
  completionTokens?: number
  totalTokens?: number
}

/** 术语重述：本次回答中命中的术语与疑似缩写 */
export interface GlossaryRestatedPayload {
  terms: Array<{
    id: number
    term: string
    matchedText: string
    definition: string | null
    status: string
    aliases: string[]
  }>
}

export interface RunCompletedPayload {
  messageId: string
  usage: RunUsage
}

export interface RunFailedPayload {
  code: number
  message: string
  /** 服务端给出的排查建议，可能为空 */
  suggestion?: string
  retryable: boolean
}

/** 事件名到载荷的映射 */
export interface AgentEventMap {
  run_started: RunStartedPayload
  agent_status: AgentStatusPayload
  task_classified: TaskClassifiedPayload
  plan_ready: PlanReadyPayload
  tool_started: ToolStartedPayload
  tool_completed: ToolCompletedPayload
  evidence_ready: EvidenceReadyPayload
  content_delta: ContentDeltaPayload
  answer_claims: AnswerClaimsPayload
  citation: CitationPayload
  glossary_restated: GlossaryRestatedPayload
  run_completed: RunCompletedPayload
  run_failed: RunFailedPayload
}

export type AgentEventType = keyof AgentEventMap

/** 判别联合：通过 event 字段即可收窄 data 类型 */
export type AgentStreamEvent = {
  [K in AgentEventType]: { event: K; data: AgentEventMap[K] }
}[AgentEventType]

export interface SseRequestOptions {
  /** 相对 API_BASE_URL 的订阅路径，如 /agent/runs/{runId}/events */
  path: string
  /** 访问令牌，通过 Authorization 头传递（故不使用 EventSource） */
  token?: string
  method?: 'GET' | 'POST'
  body?: unknown
  onEvent: (event: AgentStreamEvent) => void
  onError?: (error: ApiError) => void
  onClose?: () => void
}

export interface SseHandle {
  abort: () => void
}

const EVENT_TYPES: readonly AgentEventType[] = [
  'run_started',
  'agent_status',
  'task_classified',
  'plan_ready',
  'tool_started',
  'tool_completed',
  'evidence_ready',
  'content_delta',
  'answer_claims',
  'citation',
  'glossary_restated',
  'run_completed',
  'run_failed',
]

function isAgentEventType(value: string): value is AgentEventType {
  return (EVENT_TYPES as readonly string[]).includes(value)
}

/**
 * 订阅 Agent 事件流：用 fetch + ReadableStream 手写 SSE 解析，
 * 以便带上 Authorization 头（EventSource 不支持自定义请求头）。
 */
export function openSseStream(options: SseRequestOptions): SseHandle {
  const controller = new AbortController()
  const headers: Record<string, string> = { Accept: 'text/event-stream' }
  if (options.token) {
    headers.Authorization = `Bearer ${options.token}`
  }
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json'
  }
  void consume(options, headers, controller)

  return {
    abort: () => {
      controller.abort()
    },
  }
}

async function consume(
  options: SseRequestOptions,
  headers: Record<string, string>,
  controller: AbortController,
): Promise<void> {
  const method = options.method ?? 'GET'
  try {
    const response = await fetch(`${API_BASE_URL}${options.path}`, {
      method,
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
      signal: controller.signal,
      credentials: 'include',
    })

    if (!response.ok || !response.body) {
      options.onError?.(
        new ApiError({
          code: response.status,
          message: `事件流连接失败（HTTP ${response.status}）`,
          status: response.status,
          traceId: response.headers.get('X-Trace-Id') ?? '',
          data: null,
        }),
      )
      return
    }

    const reader = response.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let remainder = ''
    while (true) {
      const chunk = await reader.read()
      if (chunk.done) {
        break
      }
      remainder = dispatchBlocks(remainder + decoder.decode(chunk.value, { stream: true }), options)
    }
    // 收尾：补一个空行，确保最后一个未以空行结束的事件块也被派发
    dispatchBlocks(`${remainder}${decoder.decode()}\n\n`, options)
  } catch (error) {
    if (!controller.signal.aborted) {
      options.onError?.(toApiError(error))
    }
  } finally {
    if (!controller.signal.aborted) {
      options.onClose?.()
    }
  }
}

/** 按空行切分事件块，返回尚未收齐的尾部数据 */
function dispatchBlocks(buffer: string, options: SseRequestOptions): string {
  const blocks = buffer.replace(/\r\n/g, '\n').split('\n\n')
  const remainder = blocks.pop() ?? ''
  for (const block of blocks) {
    dispatchBlock(block, options)
  }
  return remainder
}

function dispatchBlock(block: string, options: SseRequestOptions): void {
  let eventName = ''
  const dataLines: string[] = []

  for (const line of block.split('\n')) {
    if (!line || line.startsWith(':')) {
      continue
    }
    const colonIndex = line.indexOf(':')
    const field = colonIndex === -1 ? line : line.slice(0, colonIndex)
    const rawValue = colonIndex === -1 ? '' : line.slice(colonIndex + 1)
    const value = rawValue.startsWith(' ') ? rawValue.slice(1) : rawValue
    if (field === 'event') {
      eventName = value
    } else if (field === 'data') {
      dataLines.push(value)
    }
  }

  if (!eventName || dataLines.length === 0 || !isAgentEventType(eventName)) {
    return
  }

  const rawData = dataLines.join('\n')
  try {
    const payload = JSON.parse(rawData) as AgentEventMap[AgentEventType]
    options.onEvent({ event: eventName, data: payload } as AgentStreamEvent)
  } catch {
    options.onError?.(
      new ApiError({
        code: ResultCode.INTERNAL_ERROR,
        message: '事件载荷解析失败',
        status: 200,
        traceId: '',
        data: rawData,
      }),
    )
  }
}

function toApiError(error: unknown): ApiError {
  if (error instanceof ApiError) {
    return error
  }
  const message = error instanceof Error ? error.message : '事件流已中断'
  return new ApiError({ code: 0, message, status: 0, traceId: '', data: null })
}
