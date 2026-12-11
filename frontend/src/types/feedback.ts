export type FeedbackRating = 'GOOD' | 'BAD'

/** 回答反馈响应 */
export interface AnswerFeedback {
  id: number
  messageId: number
  runId: number | null
  modelName: string | null
  rating: FeedbackRating
  comment: string | null
  createdAt: string
}

/** 会话内已评价消息 */
export interface FeedbackSummary {
  messageId: number
  rating: FeedbackRating
}
