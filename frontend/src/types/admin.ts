import type { UserRole, UserStatus } from '@/types/auth'

/** 管理端用户行，与后端 AdminUserItem 一致，不含密码等敏感字段 */
export interface AdminUserRow {
  id: number
  email: string
  displayName: string
  roleCode: UserRole
  status: UserStatus
  mentorVerified: boolean
  researchField: string | null
  profilePublic: boolean
  createdAt: string
  lastLoginAt: string | null
}

/** 管理端用户统计，与后端 AdminUserStats 一致 */
export interface AdminUserStats {
  total: number
  active: number
  disabled: number
  mentors: number
}

/** 管理端用户查询参数，空值表示不过滤 */
export interface AdminUserQuery {
  keyword?: string
  status?: UserStatus | ''
  role?: UserRole | ''
  mentorVerified?: boolean | null
  pageNum: number
  pageSize: number
}

/** 重置密码结果，临时密码只在本响应中出现一次 */
export interface ResetPasswordResult {
  temporaryPassword: string
}

/** 批量操作结果：updated 实际生效数，skipped 跳过数（当前管理员、已注销或重复） */
export interface AdminUserBatchResult {
  updated: number
  skipped: number
}
