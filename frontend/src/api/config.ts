import { http } from '@/request/http'
import type { PlatformConfigMap, PlatformConfigUpdate } from '@/types/config'

/** 平台参数总览（ADMIN），返回 configKey -> configValue */
export function fetchPlatformConfig(): Promise<PlatformConfigMap> {
  return http.get<PlatformConfigMap>('/v1/admin/config')
}

/** 更新平台参数（ADMIN），仅提交变更过的键值，返回更新后的全量参数 */
export function updatePlatformConfig(payload: PlatformConfigUpdate): Promise<PlatformConfigMap> {
  return http.put<PlatformConfigMap>('/v1/admin/config', payload)
}
