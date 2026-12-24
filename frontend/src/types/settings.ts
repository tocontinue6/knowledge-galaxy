/** 账户资料，与后端 SettingsProfileResponse 一致 */
export interface SettingsProfile {
  id: number
  email: string
  displayName: string
  roleCode: string
  status: string
  mentorVerified: boolean
  researchField: string | null
  researchInterests: string | null
  bio: string | null
  profilePublic: boolean
  lastLoginAt: string | null
  createdAt: string
}

/** 个人科研档案更新请求 */
export interface ProfileUpdateInput {
  displayName: string
  researchField?: string | null
  researchInterests?: string | null
  bio?: string | null
  profilePublic?: boolean
}

/** 模型配置只读展示，不含密钥 */
export interface ModelSettings {
  provider: string
  chatModel: string
  embeddingModel: string
  embeddingDim: number
  configured: boolean
  degraded: boolean
  note: string
}

/** 数据导出占位统计 */
export interface ExportSummary {
  exportedAt: string
  projectCount: number
  paperCount: number
  knowledgeCount: number
  conversationCount: number
  note: string
}

/** 任务清理结果 */
export interface TaskCleanupResult {
  removed: number
  retentionDays: number
}

/** 审计日志项 */
export interface AuditLogItem {
  id: number
  actorId: number | null
  action: string
  targetType: string | null
  targetId: number | null
  detail: string | null
  ip: string | null
  traceId: string | null
  createdAt: string
}

/** 审计日志查询参数 */
export interface AuditLogQuery {
  userId?: number
  action?: string
  targetType?: string
  targetId?: number
  from?: string
  to?: string
  pageNum: number
  pageSize: number
}

/** 启动模式：快速进入 / 展示产品介绍 / 每次询问 */
export type StartupMode = 'AUTO_FAST' | 'SHOW_INTRO' | 'ASK_EACH_TIME'

/** 启动偏好（服务端持久化） */
export interface StartupPreference {
  startupMode: StartupMode
  onboardingCompleted: boolean
  lastIntroVersion: string | null
  reduceMotion: boolean
}

/** 更新启动偏好：字段为空表示保持原值 */
export interface StartupPreferenceUpdate {
  startupMode?: StartupMode
  onboardingCompleted?: boolean
  lastIntroVersion?: string | null
  reduceMotion?: boolean
}
