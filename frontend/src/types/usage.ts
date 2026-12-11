/** 用量账单查询参数：日期为 yyyy-MM-dd，空值表示不限 */
export interface UsageQuery {
  from: string
  to: string
  projectId?: number | null
  modelName?: string | null
  billSource?: string | null
}

/** 按模型维度的用量统计 */
export interface UsageModelStat {
  modelName: string | null
  billSource: string
  runs: number
  promptTokens: number
  completionTokens: number
  totalTokens: number
  costMicros: number
}

/** 按项目维度的用量统计 */
export interface UsageProjectStat {
  projectId: number | null
  projectName: string | null
  runs: number
  totalTokens: number
  costMicros: number
}

/** 用量汇总，费用单位为微分 */
export interface UsageSummary {
  from: string
  to: string
  totalRuns: number
  totalPromptTokens: number
  totalCompletionTokens: number
  totalTokens: number
  totalCostMicros: number
  platformCostMicros: number
  byokCostMicros: number
  platformRuns: number
  byokRuns: number
  byModel: UsageModelStat[]
  byProject: UsageProjectStat[]
}

/** 账单明细：每次运行一行 */
export interface UsageRunItem {
  id: number
  runId: number | null
  taskId: number | null
  projectId: number | null
  projectName: string | null
  modelName: string | null
  billSource: string
  multiplierBp: number
  fallback: boolean
  action: string
  promptTokens: number
  completionTokens: number
  totalTokens: number
  costMicros: number
  createdAt: string
}

/** 用量预估结果：与后端 UsageEstimateResponse 一致 */
export interface UsageEstimateResult {
  paperId: number | null
  action: string
  sourceChars: number
  estimatedPromptTokens: number
  estimatedCompletionTokens: number
  estimatedTotalTokens: number
  estimatedCostMicros: number
  currency: string
  billSource: string
  thresholdTokens: number
  requiresConfirm: boolean
  modelName: string
  multiplierBp: number
  free: boolean
}
