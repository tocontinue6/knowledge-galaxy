/** 模型档案：平台共享或用户 BYOK，密钥只返回掩码 */
export interface ModelProfile {
  id: number
  userId: number
  platform: boolean
  name: string
  provider: string
  baseUrl: string
  modelName: string
  keyMask: string | null
  hasKey: boolean
  inputPricePer1k: number | null
  outputPricePer1k: number | null
  isDefault: boolean
  status: string
  lastTestedAt: string | null
  createdAt: string
}

/** 新建/更新模型档案；apiKey 留空表示沿用旧密钥 */
export interface ModelProfileInput {
  name: string
  provider: string
  baseUrl: string
  modelName: string
  apiKey?: string
  inputPricePer1k?: number
  outputPricePer1k?: number
  isDefault?: boolean
}

export interface ModelProfileTestResult {
  id: number
  success: boolean
  latencyMs: number
  modelName: string
  reply: string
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
