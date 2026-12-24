import { http } from '@/request/http'
import type {
  ExportSummary,
  ModelSettings,
  ProfileUpdateInput,
  SettingsProfile,
  StartupPreference,
  StartupPreferenceUpdate,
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

/** 修改密码：原密码错误时后端返回 40101；无密码账号（Zotero 自动建号）首次设置原密码可传空串 */
export function changePassword(oldPassword: string, newPassword: string): Promise<null> {
  return http.put<null>('/v1/settings/password', { oldPassword, newPassword })
}

/** 补设登录邮箱：仅当前无邮箱的账号可设置一次 */
export function setLoginEmail(email: string): Promise<null> {
  return http.put<null>('/v1/settings/login-email', { email })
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

/** 查询启动偏好 */
export function fetchStartupPreference(): Promise<StartupPreference> {
  return http.get<StartupPreference>('/v1/settings/startup')
}

/** 更新启动偏好（局部更新，未传字段保持原值） */
export function updateStartupPreference(payload: StartupPreferenceUpdate): Promise<StartupPreference> {
  return http.put<StartupPreference>('/v1/settings/startup', payload)
}
