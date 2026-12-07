import { http } from '@/request/http'
import type { UserDirectoryItem } from '@/types/user'

/** 按昵称或邮箱搜索用户，用于定向分享 */
export function searchUsers(keyword: string): Promise<UserDirectoryItem[]> {
  return http.get<UserDirectoryItem[]>('/v1/users/search', { keyword })
}
