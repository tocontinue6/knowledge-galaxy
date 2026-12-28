/** 会话列表项，与后端 ConversationResponse 一致 */
export interface ConversationItem {
  id: number
  projectId: number | null
  /** 会话绑定的论文；null 表示非论文会话 */
  paperId: number | null
  /** 论文标题，便于侧栏展示；无绑定或论文不可读时为空 */
  paperTitle?: string | null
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
  /** 1 归档，0 正常 */
  archived: number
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
  /** 关系引用时指向知识关系；原文引用为空 */
  relationId?: number | null
  /** CHUNK=原文分块引用，RELATION=知识关系引用 */
  evidenceType?: 'CHUNK' | 'RELATION'
}

/** 结论依据：每条实质结论的来源属性（HYPOTHESIS 仅探索类任务策略允许） */
export type ClaimKind = 'FACT' | 'SYNTHESIS' | 'INFERENCE' | 'HYPOTHESIS'

export interface ClaimItem {
  text: string
  kind: ClaimKind
  evidenceRefs: number[]
  /** 模型声明为原文事实但缺少分块依据，被服务端降级为归纳 */
  downgraded: boolean
}

/** 工具计划步骤 */
export interface PlanStepItem {
  index: number
  tool: string
  argsSummary: Record<string, unknown>
  reason: string
}

export interface AgentPlanView {
  planner: string
  degraded: boolean
  steps: PlanStepItem[]
}

/** 图谱关系证据（来自 evidence_ready 事件） */
export interface GraphRelationEvidence {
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
}

/** 证据融合摘要 */
/** 证据充分性评估（v1）：任务相关的可回答性判断，不展示未经校准的置信度 */
export interface EvidenceAssessment {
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

export interface EvidenceSummary {
  chunkCount: number
  knowledgeCount: number
  relationCount: number
  relationEvidenceCount: number
  truncated: boolean
  budgetExhausted: boolean
  insufficient: boolean
  conflicts: Array<Record<string, unknown>>
  relations: GraphRelationEvidence[]
  /** 证据评估（可选字段：旧事件无该字段时照常工作） */
  assessment?: EvidenceAssessment | null
}

export type MessageRole = 'USER' | 'ASSISTANT'

export type MessageStatus =
  | 'COMPLETED'
  | 'STREAMING'
  | 'WAITING_CONFIRMATION'
  | 'CANCELLED'
  | 'FAILED'
  | 'SUPERSEDED'

/** 用户消息附带的选区上下文 */
export interface SelectionContext {
  text: string
  pageFrom: number | null
  pageTo: number | null
}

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
  /** 用户消息的选区上下文；历史消息可能为空 */
  context?: SelectionContext | null
}

/** 最近活跃会话（用于科研助手自动恢复） */
export interface RecentConversation {
  conversationId: number
  projectId: number | null
  paperId: number | null
  paperTitle: string | null
}

/** 阅读器本地历史迁移结果 */
export interface ImportReaderHistoryResult {
  conversationId: number
  importedCount: number
  existing: boolean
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
  /** 以下字段为后续版本扩展，旧运行记录可能为空 */
  plan?: AgentPlanView | null
  evidence?: EvidenceSummary | null
  claims?: ClaimItem[]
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
  /** 工具结果摘要：命中数、节点数、截断标记等 */
  summary?: Record<string, unknown> | null
}
