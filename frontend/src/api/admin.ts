import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type {
  AdminUserBatchResult,
  AdminUserQuery,
  AdminUserRow,
  AdminUserStats,
  ResetPasswordResult,
} from '@/types/admin'
import type { UserRole, UserStatus } from '@/types/auth'

/** 管理端用户列表：keyword 匹配昵称或邮箱，其余条件为空表示不过滤 */
export function fetchAdminUsers(query: AdminUserQuery): Promise<PageResult<AdminUserRow>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  if (query.keyword?.trim()) {
    params.keyword = query.keyword.trim()
  }
  if (query.status) {
    params.status = query.status
  }
  if (query.role) {
    params.role = query.role
  }
  if (query.mentorVerified !== undefined && query.mentorVerified !== null) {
    params.mentorVerified = query.mentorVerified
  }
  return http.get<PageResult<AdminUserRow>>('/v1/admin/users', params)
}

/** 管理端用户统计 */
export function fetchAdminUserStats(): Promise<AdminUserStats> {
  return http.get<AdminUserStats>('/v1/admin/users/stats')
}

/** 启用 / 禁用账号 */
export function updateAdminUserStatus(id: number, status: UserStatus): Promise<AdminUserRow> {
  return http.put<AdminUserRow>(`/v1/admin/users/${id}/status`, { status })
}

/** 设置导师认证标记 */
export function updateAdminUserMentor(
  id: number,
  mentorVerified: boolean,
): Promise<AdminUserRow> {
  return http.put<AdminUserRow>(`/v1/admin/users/${id}/mentor`, { mentorVerified })
}

/** 重置密码：返回一次性临时密码，关闭弹窗后不可再查看 */
export function resetAdminUserPassword(id: number): Promise<ResetPasswordResult> {
  return http.post<ResetPasswordResult>(`/v1/admin/users/${id}/reset-password`)
}

/** 批量启用 / 禁用账号：后端自动跳过当前管理员 */
export function batchUpdateAdminUserStatus(
  userIds: number[],
  status: UserStatus,
): Promise<AdminUserBatchResult> {
  return http.post<AdminUserBatchResult>('/v1/admin/users/batch/status', { userIds, status })
}

/** 批量调整角色：后端自动跳过当前管理员 */
export function batchUpdateAdminUserRole(
  userIds: number[],
  roleCode: UserRole,
): Promise<AdminUserBatchResult> {
  return http.post<AdminUserBatchResult>('/v1/admin/users/batch/role', { userIds, roleCode })
}

/** 批量注销账号（软删除）：后端自动跳过当前管理员 */
export function batchDeleteAdminUsers(userIds: number[]): Promise<AdminUserBatchResult> {
  return http.post<AdminUserBatchResult>('/v1/admin/users/batch/delete', { userIds })
}
