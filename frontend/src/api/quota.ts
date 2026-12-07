import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type {
  AdminQuotaQuery,
  AdminQuotaRow,
  AiPlan,
  MyQuota,
  PlanUpsertInput,
  QuotaAdjustInput,
  QuotaUsageItem,
} from '@/types/quota'

/** 我的当月 AI 额度，当月无额度时后端按基础版自动开通 */
export function fetchMyQuota(): Promise<MyQuota> {
  return http.get<MyQuota>('/v1/quota/my')
}

/** 可订阅的套餐（启用中） */
export function fetchAvailablePlans(): Promise<AiPlan[]> {
  return http.get<AiPlan[]>('/v1/quota/plans')
}

/** 管理端额度总览：按邮箱/昵称搜索 */
export function fetchAdminQuotas(query: AdminQuotaQuery): Promise<PageResult<AdminQuotaRow>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  if (query.keyword?.trim()) {
    params.keyword = query.keyword.trim()
  }
  return http.get<PageResult<AdminQuotaRow>>('/v1/admin/quotas', params)
}

/** 管理端调整用户当月额度与套餐 */
export function adjustUserQuota(userId: number, payload: QuotaAdjustInput): Promise<AdminQuotaRow> {
  return http.put<AdminQuotaRow>(`/v1/admin/quotas/${userId}`, payload)
}

/** 管理端查看用户用量流水 */
export function fetchUserUsage(
  userId: number,
  pageNum: number,
  pageSize: number,
): Promise<PageResult<QuotaUsageItem>> {
  return http.get<PageResult<QuotaUsageItem>>(`/v1/admin/quotas/${userId}/usage`, {
    pageNum,
    pageSize,
  })
}

/** 管理端套餐列表（含已停用） */
export function fetchAdminPlans(): Promise<AiPlan[]> {
  return http.get<AiPlan[]>('/v1/admin/plans')
}

/** 管理端新建套餐 */
export function createPlan(payload: PlanUpsertInput): Promise<AiPlan> {
  return http.post<AiPlan>('/v1/admin/plans', payload)
}

/** 管理端编辑套餐 */
export function updatePlan(id: number, payload: PlanUpsertInput): Promise<AiPlan> {
  return http.put<AiPlan>(`/v1/admin/plans/${id}`, payload)
}

/** 管理端删除套餐（软删除） */
export function deletePlan(id: number): Promise<null> {
  return http.delete<null>(`/v1/admin/plans/${id}`)
}
