import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type { KnowledgeItem } from '@/types/knowledge'
import type {
  ChatMessage,
  ConversationItem,
  RegenerateResult,
  SendMessageResult,
} from '@/types/assistant'

export interface ConversationQuery {
  projectId?: number
  /** 按标题模糊搜索 */
  keyword?: string
  /** 仅返回收藏会话 */
  favoriteOnly?: boolean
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
  if (query.keyword) {
    params.keyword = query.keyword
  }
  if (query.favoriteOnly) {
    params.favoriteOnly = true
  }
  if (query.category) {
    params.category = query.category
  }
  return http.get<PageResult<ConversationItem>>('/v1/conversations', params)
}

/** 当前用户使用过的会话分类（去重，最多 50 个） */
export function fetchConversationCategories(): Promise<string[]> {
  return http.get<string[]>('/v1/conversations/categories')
}

/** 新建会话；projectId 为空表示通用助手（无检索证据） */
export function createConversation(payload: {
  projectId?: number | null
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

/** 发送消息：立即返回 runId，正文通过 SSE 订阅；modelProfileId 为空表示平台默认模型 */
export function sendMessage(
  conversationId: number,
  content: string,
  modelProfileId?: number | null,
): Promise<SendMessageResult> {
  const payload: { content: string; modelProfileId?: number } = { content }
  if (modelProfileId) {
    payload.modelProfileId = modelProfileId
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
