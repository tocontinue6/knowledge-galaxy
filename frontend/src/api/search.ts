import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type { PublicAchievementItem, PublicGroupItem, PublicResourceQuery } from '@/types/search'

/** 把公开资源查询条件转为请求参数，空关键字不传 */
function toPublicParams(query: PublicResourceQuery): Record<string, unknown> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  const keyword = query.keyword?.trim()
  if (keyword) {
    params.keyword = keyword
  }
  return params
}

/** 公开成果列表：仅返回已公开的成果 */
export function fetchPublicAchievements(
  query: PublicResourceQuery,
): Promise<PageResult<PublicAchievementItem>> {
  return http.get<PageResult<PublicAchievementItem>>(
    '/v1/public/achievements',
    toPublicParams(query),
  )
}

/** 公开小组列表：仅返回 PUBLIC + ACTIVE 的小组 */
export function fetchPublicGroups(query: PublicResourceQuery): Promise<PageResult<PublicGroupItem>> {
  return http.get<PageResult<PublicGroupItem>>('/v1/public/groups', toPublicParams(query))
}
