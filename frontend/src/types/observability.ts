/** 按模型维度的调用统计 */
export interface ModelCallStat {
  modelName: string | null
  provider: string | null
  calls: number
  successCalls: number
  /** 0-1 小数 */
  successRate: number
  avgLatencyMs: number
  promptTokens: number
  completionTokens: number
}

/** 错误码 Top 统计 */
export interface ModelCallErrorStat {
  errorCode: number | null
  calls: number
}

/** 按天调用统计 */
export interface ModelCallDailyStat {
  date: string
  calls: number
  successCalls: number
  successRate: number
  avgLatencyMs: number
}

/** 管理端模型调用看板 */
export interface ModelCallOverview {
  from: string
  to: string
  totalCalls: number
  successCalls: number
  successRate: number
  p95LatencyMs: number
  avgLatencyMs: number
  byModel: ModelCallStat[]
  topErrors: ModelCallErrorStat[]
  daily: ModelCallDailyStat[]
}

/** 用户侧模型状态：样本不足时前端标注 */
export interface ModelStatusItem {
  modelName: string | null
  modelProfileId: number | null
  calls: number
  successCalls: number
  successRate: number
  avgLatencyMs: number
  sampleSufficient: boolean
}
