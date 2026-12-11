import { http } from '@/request/http'
import type { AnswerFeedback, FeedbackRating, FeedbackSummary } from '@/types/feedback'

/** 提交或修改回答评价 */
export function submitAnswerFeedback(
  messageId: number,
  rating: FeedbackRating,
  comment?: string,
): Promise<AnswerFeedback> {
  return http.put<AnswerFeedback>(`/v1/messages/${messageId}/feedback`, {
    rating,
    comment: comment ?? null,
  })
}

/** 取消回答评价 */
export function cancelAnswerFeedback(messageId: number): Promise<null> {
  return http.delete<null>(`/v1/messages/${messageId}/feedback`)
}

/** 会话内已评价消息，用于回填点赞/点踩状态 */
export function fetchConversationFeedback(conversationId: number): Promise<FeedbackSummary[]> {
  return http.get<FeedbackSummary[]>(`/v1/conversations/${conversationId}/feedback`)
}
