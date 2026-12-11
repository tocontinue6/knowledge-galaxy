/** 会话列表项，与后端 ConversationResponse 一致 */
export interface ConversationItem {
  id: number
  projectId: number | null
  /** 会话锁定模型；null 表示未锁定 */
  modelProfileId: number | null
  /** 解析后的有效模型；null 表示平台默认 */
  effectiveModelProfileId: number | null
  title: string | null
  messageCount: number
  lastMessageAt: string | null
  createdAt: string
  /** 1 置顶，0 未置顶 */
  isPinned: number
  /** 1 收藏，0 未收藏 */
  isFavorite: number
  /** 用户自定义分类，可为空 */
  category: string | null
}

/** 引用项，pageNumber 为 PDF 物理页（1 起），paragraphIndex 为 DOCX 段落序号 */
export interface CitationItem {
  id: number
  paperId: number
  paperTitle: string
  chunkId: number | null
  pageNumber: number | null
  paragraphIndex: number | null
  evidenceText: string | null
  score: number | null
}

export type MessageRole = 'USER' | 'ASSISTANT'

export type MessageStatus =
  | 'COMPLETED'
  | 'STREAMING'
  | 'WAITING_CONFIRMATION'
  | 'CANCELLED'
  | 'FAILED'
  | 'SUPERSEDED'

/** 会话消息，ASSISTANT 消息带 agentRunId 与已校验引用 */
export interface ChatMessage {
  id: number
  conversationId: number
  agentRunId: number | null
  parentMessageId: number | null
  role: MessageRole
  content: string
  status: MessageStatus
  modelName: string | null
  createdAt: string
  citations: CitationItem[]
}

export interface SendMessageResult {
  userMessageId: number
  assistantMessageId: number
  runId: number
}

export interface RegenerateResult {
  userMessageId: number
  assistantMessageId: number
  runId: number
}

/** 工具调用明细：只展示名称、状态与耗时 */
export interface ToolCallItem {
  id: number
  toolName: string
  status: string
  durationMs: number | null
  createdAt: string
}

/** 运行用量：平台与 BYOK 共用，billSource 区分是否扣积分 */
export interface RunUsageView {
  promptTokens: number | null
  completionTokens: number | null
  costMicros: number | null
  billSource: string
  modelName: string | null
  /** 本次用量是否由主模型失败自动回退平台产生 */
  fallback: boolean
}

/** 本次回答中被重述的术语：可展开释义，也可发起人工纠正 */
export interface GlossaryHit {
  id: number
  term: string
  matchedText: string
  definition: string | null
  status: string
  aliases: string[]
}

/** 后台文档动作产物引用：taskId 为空表示同步问答 */
export interface RunArtifact {
  type: string
  id: number | null
  status: string
  taskId: number | null
  cached: boolean
}

/** Agent 运行详情，用于断线恢复 */
export interface AgentRunDetail {
  runId: number
  conversationId: number | null
  projectId: number | null
  agentType: string
  status: string
  currentStage: string | null
  inputText: string | null
  messageId: number | null
  content: string
  citations: CitationItem[]
  toolCalls: ToolCallItem[]
  errorCode: string | null
  errorMessage: string | null
  startedAt: string | null
  endedAt: string | null
  modelProfileId: number | null
  usage: RunUsageView | null
  glossaryHits: GlossaryHit[]
  artifact: RunArtifact | null
}

export interface ConfirmRunResult {
  runId: number
  status: string
  knowledgeId: number | null
}

/** SSE 工具事件在前端的内存结构 */
export interface ToolCallView {
  toolCallId: string
  toolName: string
  status: 'RUNNING' | 'COMPLETED' | 'FAILED' | 'WAITING_CONFIRMATION'
  durationMs: number | null
}
