/** 平台模型目录条目：价格单位为「微分 / 千 token」，倍率为万分比 */
export interface ModelCatalogItem {
  id: number
  modelName: string
  displayName: string
  provider: string
  capabilityTags: string | null
  contextLength: number | null
  inputPricePer1k: number | null
  outputPricePer1k: number | null
  /** 倍率，万分比；10000 = 1 倍 */
  multiplierBp: number
  free: boolean
  /** 是否为当前平台默认模型对应的条目 */
  current: boolean
  active: boolean
  sortNo: number
  remark: string | null
  createdAt: string
}

/** 新建/编辑目录条目，字段与后端 ModelCatalogRequest 一致 */
export interface ModelCatalogInput {
  modelName: string
  displayName: string
  provider: string
  capabilityTags?: string | null
  contextLength?: number | null
  inputPricePer1k?: number | null
  outputPricePer1k?: number | null
  multiplierBp?: number | null
  free: boolean
  active: boolean
  sortNo?: number | null
  remark?: string | null
}

/** 倍率万分比换算为展示倍数 */
export function multiplierOf(item: ModelCatalogItem | null | undefined): number {
  if (!item) {
    return 1
  }
  return Math.round(item.multiplierBp) / 10000
}
