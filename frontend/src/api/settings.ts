import { http } from '@/request/http'
import type {
  ExportSummary,
  ModelSettings,
  ProfileUpdateInput,
  SettingsProfile,
  TaskCleanupResult,
} from '@/types/settings'

/** 账户资料 */
export function fetchSettingsProfile(): Promise<SettingsProfile> {
  return http.get<SettingsProfile>('/v1/settings/profile')
}

/** 修改账户资料与个人科研档案 */
export function updateSettingsProfile(payload: ProfileUpdateInput): Promise<SettingsProfile> {
  return http.put<SettingsProfile>('/v1/settings/profile', payload)
}

/** 修改密码：原密码错误时后端返回 40101 */
export function changePassword(oldPassword: string, newPassword: string): Promise<null> {
  return http.put<null>('/v1/settings/password', { oldPassword, newPassword })
}

/** 模型配置（只读） */
export function fetchModelSettings(): Promise<ModelSettings> {
  return http.get<ModelSettings>('/v1/settings/model')
}

/** 数据导出占位 */
export function fetchExportSummary(): Promise<ExportSummary> {
  return http.get<ExportSummary>('/v1/settings/export')
}

/** 清理终态任务 */
export function cleanupTasks(retentionDays: number): Promise<TaskCleanupResult> {
  return http.post<TaskCleanupResult>('/v1/settings/tasks/cleanup', undefined, {
    params: { retentionDays },
  })
}
