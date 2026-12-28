/** 模型档案：平台共享或用户 BYOK，密钥只返回掩码 */
export interface ModelProfile {
  id: number
  userId: number
  platform: boolean
  name: string
  provider: string
  baseUrl: string
  modelName: string
  /** 上下文长度（tokens），仅展示 */
  contextLength: number | null
  /** 单次输出上限（tokens） */
  maxTokens: number | null
  /** 能力标签，逗号分隔：reasoning,vision,tool,long-context */
  capabilityTags: string | null
  keyMask: string | null
  hasKey: boolean
  inputPricePer1k: number | null
  outputPricePer1k: number | null
  isDefault: boolean
  /** 向量模型名；useForEmbedding=true 时有值 */
  embeddingModelName: string | null
  embeddingDim: number | null
  /** 是否用作检索向量来源 */
  useForEmbedding: boolean
  status: string
  lastTestedAt: string | null
  lastLatencyMs: number | null
  createdAt: string
}

/** 导出条目：只含可公开配置，不含密钥、默认与状态 */
export interface ModelProfileExportItem {
  name: string
  provider: string
  baseUrl: string
  modelName: string
  contextLength: number | null
  maxTokens: number | null
  capabilityTags: string | null
  inputPricePer1k: number | null
  outputPricePer1k: number | null
}

/** 导入条目：可带 apiKey（外部导出），平台自身导出不含密钥 */
export interface ModelProfileImportItem extends ModelProfileExportItem {
  apiKey?: string
}

export interface ModelProfileImportFailure {
  index: number
  name: string | null
  reason: string
}

export interface ModelProfileImportResult {
  created: number
  failed: ModelProfileImportFailure[]
}

/** 新建/更新模型档案；apiKey 留空表示沿用旧密钥 */
export interface ModelProfileInput {
  name: string
  provider: string
  baseUrl: string
  modelName: string
  apiKey?: string
  contextLength?: number
  maxTokens?: number
  capabilityTags?: string
  inputPricePer1k?: number
  outputPricePer1k?: number
  isDefault?: boolean
  embeddingModelName?: string
  embeddingDim?: number
  useForEmbedding?: boolean
}

export interface ModelProfileTestResult {
  id: number
  success: boolean
  latencyMs: number
  modelName: string
  reply: string
  /** 本次测试是否顺带关闭了演示模式 */
  demoModeDisabled: boolean
}

/** 用户 AI 偏好：演示模式（离线）/ 真实调用 */
export interface AiPreference {
  demoMode: boolean
  /** 是否用户手动设置；手动开启时自动解除规则不覆盖 */
  manualOverride: boolean
  /** 主模型失败时是否自动回退平台模型，默认关闭 */
  fallbackEnabled: boolean
  platformProvider: string
  /** 平台未配置真实模型时默认开启演示模式 */
  defaultDemoMode: boolean
  /** 当前账号是否允许使用服务端平台模型 API Key（仅演示账号） */
  platformAllowed: boolean
}

/** 保存前连通性测试入参；apiKey 为空且 profileId 非空时使用已存密钥 */
export interface ModelProfileDraftTestInput {
  provider: string
  baseUrl: string
  modelName: string
  apiKey?: string
  profileId?: number
  maxTokens?: number
}

/** 保存前连通性测试结果：失败也返回结构化信息，供行内卡片展示 */
export interface ModelProfileDraftTestResult {
  success: boolean
  latencyMs: number
  modelName: string
  reply: string | null
  httpStatus: number | null
  errorSummary: string | null
  suggestions: string[]
}

/** 拉取供应商模型列表入参 */
export interface AvailableModelsInput {
  baseUrl: string
  apiKey?: string
  profileId?: number
}

/** 拉取供应商模型列表结果；失败时 models 为空，message 给原因 */
export interface AvailableModelsResult {
  models: string[]
  message: string
}

/** 调用演示结果：真实发起一次对话调用后的模型回显与回答 */
export interface ModelProfileDemoResult {
  profileId: number
  provider: string
  modelName: string
  latencyMs: number
  answer: string
  promptTokens: number
  completionTokens: number
}
