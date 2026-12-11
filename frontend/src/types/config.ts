/**
 * 平台参数配置：与后端 sys_platform_config 一一对应。
 * 后端以字符串存储参数值，接口返回 key -> value 的对象，前端负责按数值渲染与校验。
 */

/** 平台参数键名，与后端 ConfigService 常量保持一致 */
export const CONFIG_KEYS = {
  maxPerMentor: 'group.max_per_mentor',
  maxMembers: 'group.max_members',
  reviewDeadlineDays: 'group.application_review_days',
  freeTokensMonthly: 'ai.free_tokens_monthly',
} as const

/** 参数取值范围与兜底值，与后端 ConfigService 校验规则保持一致 */
export const CONFIG_LIMITS = {
  maxPerMentor: { min: 1, max: 50, fallback: 5 },
  maxMembers: { min: 3, max: 500, fallback: 50 },
  reviewDeadlineDays: { min: 1, max: 60, fallback: 7 },
  freeTokensMonthly: { min: 0, max: 100000000, fallback: 0 },
} as const

/** 全部参数键值，与后端 GET /api/v1/admin/config 返回一致 */
export type PlatformConfigMap = Record<string, string>

/** 平台参数表单值：数字输入框可能回传 undefined，提交前统一校验收敛 */
export interface PlatformConfigForm {
  /** 每位导师最多可创建的进行中小组数量 */
  maxPerMentor: number | undefined
  /** 每个科研小组最大成员数 */
  maxMembers: number | undefined
  /** 加入申请审核时限（天） */
  reviewDeadlineDays: number | undefined
  /** 每月平台模型免费 token 池，0 表示不启用 */
  freeTokensMonthly: number | undefined
}

/** 平台参数更新请求：configKey -> configValue，与后端 PUT /api/v1/admin/config 一致 */
export type PlatformConfigUpdate = Record<string, number>
