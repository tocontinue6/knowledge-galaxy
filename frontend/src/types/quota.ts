/** AI 用量流水条目，与后端 QuotaUsageItem 一致，businessType 保留后端枚举值 */
export interface QuotaUsageItem {
  id: number
  businessType: string
  amount: number
  modelName: string | null
  note: string | null
  createdAt: string
}

/** 我的当月额度，与后端 QuotaSummaryResponse 一致 */
export interface MyQuota {
  planId: number | null
  planCode: string | null
  planName: string | null
  monthlyQuota: number
  usedQuota: number
  remaining: number
  periodStart: string
  periodEnd: string
  recentUsage: QuotaUsageItem[]
  /** 每月平台模型免费 token 池，0 表示未启用 */
  freeTokens: number
  /** 当月平台模型已用 token 数 */
  usedPlatformTokens: number
  /** 免费池是否已用尽（仅提示，不阻断调用） */
  freeTokensExhausted: boolean
}

/** AI 套餐，与后端 PlanResponse 一致 */
export interface AiPlan {
  id: number
  code: string
  name: string
  description: string | null
  monthlyQuota: number
  price: number
  active: boolean
  sortNo: number
}

/** 管理端额度总览行，与后端 AdminQuotaItem 一致 */
export interface AdminQuotaRow {
  userId: number
  email: string
  displayName: string
  planId: number | null
  planCode: string | null
  planName: string | null
  monthlyQuota: number
  usedQuota: number
  remaining: number
  periodStart: string | null
  periodEnd: string | null
  status: string | null
}

/** 管理端额度查询参数 */
export interface AdminQuotaQuery {
  keyword?: string
  pageNum: number
  pageSize: number
}

/** 调整额度请求：只给 planId 时按套餐默认额度重置，只给 monthlyQuota 时保留原套餐 */
export interface QuotaAdjustInput {
  planId?: number | null
  monthlyQuota?: number | null
}

/** 套餐新建/编辑请求，与后端 PlanUpsertRequest 一致 */
export interface PlanUpsertInput {
  code: string
  name: string
  description?: string | null
  monthlyQuota: number
  price?: number | null
  active?: number
  sortNo?: number
}
