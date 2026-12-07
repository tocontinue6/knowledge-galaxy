import { http } from '@/request/http'
import type { PublicProfile } from '@/types/profile'

/** 查看指定用户的公开个人主页；未公开时后端只返回展示名与公开标记 */
export function fetchPublicProfile(userId: number): Promise<PublicProfile> {
  return http.get<PublicProfile>(`/v1/users/${userId}/profile`)
}
