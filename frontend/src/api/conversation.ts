import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type { KnowledgeItem } from '@/types/knowledge'
import type {
  ChatMessage,
  ConversationItem,
  ImportReaderHistoryResult,
  RecentConversation,
  RegenerateResult,
  SelectionContext,
  SendMessageResult,
} from '@/types/assistant'

/** 会话列表范围：GENERAL 通用对话，UNASSIGNED_PAPER 未归属项目论文，NO_PROJECT 所有未归属项目对话 */
export type ConversationScope = 'GENERAL' | 'UNASSIGNED_PAPER' | 'NO_PROJECT'

export interface ConversationQuery {
  projectId?: number
  /** 按论文精确过滤 */
  paperId?: number
  /** 会话范围过滤：通用对话 / 未归属项目论文 */
  scope?: ConversationScope
  /** 按标题模糊搜索 */
  keyword?: string
  /** 仅返回收藏会话 */
  favoriteOnly?: boolean
  /** 仅返回已归档会话（默认返回未归档） */
  archived?: boolean
  /** 分类精确匹配 */
  category?: string
  pageNum: number
  pageSize: number
}

/** 会话列表：排序由服务端决定（置顶 → 最近消息 → 编号） */
export function fetchConversations(query: ConversationQuery): Promise<PageResult<ConversationItem>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  if (query.projectId) {
    params.projectId = query.projectId
  }
  if (query.paperId) {
    params.paperId = query.paperId
  }
  if (query.scope) {
    params.scope = query.scope
  }
  if (query.keyword) {
    params.keyword = query.keyword
  }
  if (query.favoriteOnly) {
    params.favoriteOnly = true
  }
  if (query.archived) {
    params.archived = true
  }
  if (query.category) {
    params.category = query.category
  }
  return http.get<PageResult<ConversationItem>>('/v1/conversations', params)
}

/** 最近活跃会话：优先带论文的会话，否则最近通用会话 */
export function fetchRecentConversation(): Promise<RecentConversation | null> {
  return http.get<RecentConversation | null>('/v1/conversations/recent')
}

export interface ImportReaderHistoryPayload {
  paperId: number
  projectId?: number | null
  sourceKey: string
  title?: string
  messages: Array<{
    role: 'USER' | 'ASSISTANT'
    content: string
    context?: SelectionContext | null
  }>
}

/** 阅读器本地历史迁移：按 sourceKey 幂等 */
export function importReaderHistory(
  payload: ImportReaderHistoryPayload,
): Promise<ImportReaderHistoryResult> {
  return http.post<ImportReaderHistoryResult>('/v1/conversations/import-reader-history', payload)
}

/** 当前用户使用过的会话分类（去重，最多 50 个） */
export function fetchConversationCategories(): Promise<string[]> {
  return http.get<string[]>('/v1/conversations/categories')
}

/** 新建会话；projectId/paperId 为空表示通用对话或独立论文会话 */
export function createConversation(payload: {
  projectId?: number | null
  paperId?: number | null
  title?: string
  category?: string | null
}): Promise<ConversationItem> {
  return http.post<ConversationItem>('/v1/conversations', payload)
}

export function fetchConversation(conversationId: number): Promise<ConversationItem> {
  return http.get<ConversationItem>(`/v1/conversations/${conversationId}`)
}

export interface UpdateConversationPayload {
  title?: string
  pinned?: boolean
  favorite?: boolean
  archived?: boolean
  /** 传空字符串表示清空分类 */
  category?: string | null
}

/** 更新会话设置：标题、置顶、收藏、分类任选其一 */
export function updateConversation(
  conversationId: number,
  payload: UpdateConversationPayload,
): Promise<ConversationItem> {
  return http.put<ConversationItem>(`/v1/conversations/${conversationId}`, payload)
}

/** 重命名会话，等价于只更新标题 */
export function renameConversation(
  conversationId: number,
  title: string,
): Promise<ConversationItem> {
  return updateConversation(conversationId, { title })
}

/** 迁移会话项目归属：projectId 为空表示移出项目，历史消息与引用保持不变 */
export function moveConversationToProject(
  conversationId: number,
  projectId: number | null,
): Promise<ConversationItem> {
  return http.put<ConversationItem>(`/v1/conversations/${conversationId}/project`, { projectId })
}

export function deleteConversation(conversationId: number): Promise<null> {
  return http.delete<null>(`/v1/conversations/${conversationId}`)
}

/** 消息列表（时间正序，含引用） */
export function fetchMessages(
  conversationId: number,
  pageNum = 1,
  pageSize = 100,
): Promise<PageResult<ChatMessage>> {
  return http.get<PageResult<ChatMessage>>(`/v1/conversations/${conversationId}/messages`, {
    pageNum,
    pageSize,
  })
}

/** 锁定/解除会话模型：modelProfileId 为空表示解除锁定 */
export function lockConversationModel(
  conversationId: number,
  modelProfileId: number | null,
): Promise<ConversationItem> {
  return http.put<ConversationItem>(`/v1/conversations/${conversationId}/model`, {
    modelProfileId,
  })
}

/** 发送消息：立即返回 runId，正文通过 SSE 订阅；带 selection 时走选区提问链路；contextNote 为「+」添加的附加参考资料说明 */
export function sendMessage(
  conversationId: number,
  content: string,
  modelProfileId?: number | null,
  selection?: SelectionContext | null,
  contextNote?: string | null,
  contextPaperIds?: number[] | null,
): Promise<SendMessageResult> {
  const payload: {
    content: string
    modelProfileId?: number
    selection?: SelectionContext
    contextNote?: string
    contextPaperIds?: number[]
  } = { content }
  if (modelProfileId) {
    payload.modelProfileId = modelProfileId
  }
  if (selection && selection.text.trim()) {
    payload.selection = selection
  }
  if (contextNote && contextNote.trim()) {
    payload.contextNote = contextNote.trim()
  }
  if (contextPaperIds && contextPaperIds.length > 0) {
    payload.contextPaperIds = [...new Set(contextPaperIds)]
  }
  return http.post<SendMessageResult>(`/v1/conversations/${conversationId}/messages`, payload)
}

/** 重新生成回答 */
export function regenerateMessage(messageId: number): Promise<RegenerateResult> {
  return http.post<RegenerateResult>(`/v1/messages/${messageId}/regenerate`)
}

/** 把回答保存为待审核知识 */
export function saveAnswerAsKnowledge(
  messageId: number,
  payload: { title?: string; knowledgeType?: string } = {},
): Promise<KnowledgeItem> {
  return http.post<KnowledgeItem>(`/v1/messages/${messageId}/save-knowledge`, payload)
}
