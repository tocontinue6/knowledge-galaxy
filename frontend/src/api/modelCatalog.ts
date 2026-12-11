import { http } from '@/request/http'
import type { ModelCatalogInput, ModelCatalogItem } from '@/types/modelCatalog'

/** 平台模型目录（启用条目，登录用户可见） */
export function fetchModelCatalog(): Promise<ModelCatalogItem[]> {
  return http.get<ModelCatalogItem[]>('/v1/ai/model-catalog')
}

/** 管理端目录列表（含停用） */
export function fetchAdminModelCatalog(): Promise<ModelCatalogItem[]> {
  return http.get<ModelCatalogItem[]>('/v1/admin/model-catalog')
}

export function createModelCatalog(input: ModelCatalogInput): Promise<ModelCatalogItem> {
  return http.post<ModelCatalogItem>('/v1/admin/model-catalog', input)
}

export function updateModelCatalog(
  id: number,
  input: ModelCatalogInput,
): Promise<ModelCatalogItem> {
  return http.put<ModelCatalogItem>(`/v1/admin/model-catalog/${id}`, input)
}

export function deleteModelCatalog(id: number): Promise<null> {
  return http.delete<null>(`/v1/admin/model-catalog/${id}`)
}
