/**
 * 「无法确认」是后端约定的缺失标记：模型无法从原文确认时按约定填写该词。
 * 摘要在页面中以灰色 + 警示图标区分，避免用户把它当成真实结论。
 */
export const UNCERTAIN_MARKER = '无法确认'

/** 值中包含「无法确认」即视为未确认，非字符串按已确认处理 */
export function isUncertainValue(value: string | null | undefined): boolean {
  return typeof value === 'string' && value.includes(UNCERTAIN_MARKER)
}
