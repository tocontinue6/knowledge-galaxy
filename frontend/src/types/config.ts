/**
 * 平台参数配置：与后端 sys_platform_config 一一对应。
 * 后端以字符串存储参数值，接口返回 key -> value 的对象，前端负责按数值渲染与校验。
 */

/** 平台参数键名，与后端 ConfigService 常量保持一致 */
export const CONFIG_KEYS = {
  freeTokensMonthly: 'ai.free_tokens_monthly',
} as const

/** 参数取值范围与兜底值，与后端 ConfigService 校验规则保持一致 */
export const CONFIG_LIMITS = {
  freeTokensMonthly: { min: 0, max: 100000000, fallback: 0 },
} as const

/** 全部参数键值，与后端 GET /api/v1/admin/config 返回一致 */
export type PlatformConfigMap = Record<string, string>

/** 平台参数表单值：数字输入框可能回传 undefined，提交前统一校验收敛 */
export interface PlatformConfigForm {
  /** 每月平台模型免费 token 池，0 表示不启用 */
  freeTokensMonthly: number | undefined
}

/** 平台参数更新请求：configKey -> configValue，与后端 PUT /api/v1/admin/config 一致 */
export type PlatformConfigUpdate = Record<string, number>
