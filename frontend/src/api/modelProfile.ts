import { http } from '@/request/http'
import type {
  ModelProfile,
  ModelProfileDemoResult,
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
