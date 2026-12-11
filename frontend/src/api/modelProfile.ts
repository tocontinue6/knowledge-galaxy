import { http } from '@/request/http'
import type {
  AiPreference,
  AvailableModelsInput,
  AvailableModelsResult,
  ModelProfile,
  ModelProfileDemoResult,
  ModelProfileDraftTestInput,
  ModelProfileDraftTestResult,
  ModelProfileExportItem,
  ModelProfileImportItem,
  ModelProfileImportResult,
  ModelProfileInput,
  ModelProfileTestResult,
} from '@/types/modelProfile'

/** 模型档案列表（平台 + 本人），只返回密钥掩码 */
export function fetchModelProfiles(): Promise<ModelProfile[]> {
  return http.get<ModelProfile[]>('/v1/ai/model-profiles')
}

export function createModelProfile(payload: ModelProfileInput): Promise<ModelProfile> {
  return http.post<ModelProfile>('/v1/ai/model-profiles', payload)
}

/** apiKey 留空表示不修改 */
export function updateModelProfile(id: number, payload: ModelProfileInput): Promise<ModelProfile> {
  return http.put<ModelProfile>(`/v1/ai/model-profiles/${id}`, payload)
}

/** 保存前连通性测试：失败也返回结构化结果，用于行内展示 */
export function draftTestModelProfile(
  payload: ModelProfileDraftTestInput,
): Promise<ModelProfileDraftTestResult> {
  return http.post<ModelProfileDraftTestResult>('/v1/ai/model-profiles/draft-test', payload)
}

/** 拉取供应商模型列表：失败返回原因，前端继续允许手填 */
export function fetchAvailableModels(
  payload: AvailableModelsInput,
): Promise<AvailableModelsResult> {
  return http.post<AvailableModelsResult>('/v1/ai/model-profiles/available-models', payload)
}

export function deleteModelProfile(id: number): Promise<null> {
  return http.delete<null>(`/v1/ai/model-profiles/${id}`)
}

export function testModelProfile(id: number): Promise<ModelProfileTestResult> {
  return http.post<ModelProfileTestResult>(`/v1/ai/model-profiles/${id}/test`)
}

/** 调用演示：用自有档案真实发起一次对话调用，密钥只在服务端使用 */
export function demoModelProfile(
  id: number,
  prompt?: string,
): Promise<ModelProfileDemoResult> {
  return http.post<ModelProfileDemoResult>(`/v1/ai/model-profiles/${id}/demo`, { prompt })
}

/** 设为账号默认模型：之后新会话自动使用该档案 */
export function setDefaultModelProfile(id: number): Promise<ModelProfile> {
  return http.post<ModelProfile>(`/v1/ai/model-profiles/${id}/default`)
}

/** 取消默认：回到平台默认模型 */
export function clearDefaultModelProfile(): Promise<null> {
  return http.post<null>('/v1/ai/model-profiles/default/clear')
}

/** 按档案重建向量：切换向量来源后必须执行，否则查询向量与库内向量不同源 */
export function rebuildModelVectors(id: number): Promise<{ projects: number }> {
  return http.post<{ projects: number }>(`/v1/ai/model-profiles/${id}/rebuild-vectors`)
}

/** 启用/停用档案：停用后不再出现在切换面板 */
export function updateModelProfileStatus(
  id: number,
  status: 'ACTIVE' | 'DISABLED',
): Promise<ModelProfile> {
  return http.post<ModelProfile>(`/v1/ai/model-profiles/${id}/status`, { status })
}

/** 复制档案：复制配置与已存密钥，不复制默认与向量来源标记 */
export function duplicateModelProfile(id: number): Promise<ModelProfile> {
  return http.post<ModelProfile>(`/v1/ai/model-profiles/${id}/duplicate`)
}

/** 导出本人档案配置，不含任何密钥字段 */
export function fetchModelProfileExport(): Promise<ModelProfileExportItem[]> {
  return http.get<ModelProfileExportItem[]>('/v1/ai/model-profiles/export')
}

/** 批量导入档案，逐行返回失败原因 */
export function importModelProfiles(
  items: ModelProfileImportItem[],
): Promise<ModelProfileImportResult> {
  return http.post<ModelProfileImportResult>('/v1/ai/model-profiles/import', { items })
}

/** 用户 AI 偏好：演示模式当前值与平台默认值 */
export function fetchAiPreference(): Promise<AiPreference> {
  return http.get<AiPreference>('/v1/ai/preferences')
}

/** 切换演示模式：开启后所有 Agent 调用强制离线 Mock */
export function setAiDemoMode(enabled: boolean): Promise<AiPreference> {
  return http.put<AiPreference>('/v1/ai/preferences/demo-mode', { enabled })
}

/** 主模型失败时自动回退平台模型 */
export function setAiFallback(enabled: boolean): Promise<AiPreference> {
  return http.put<AiPreference>('/v1/ai/preferences/fallback', { enabled })
}
