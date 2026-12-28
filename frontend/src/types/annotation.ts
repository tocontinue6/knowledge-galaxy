/** 批注类型（六类，与后端 biz_paper_annotation.annotation_type 取值一致） */
export type AnnotationType = 'HIGHLIGHT' | 'UNDERLINE' | 'TEXT' | 'NOTE' | 'AREA' | 'INK'

export const ANNOTATION_TYPE_LABELS: Record<AnnotationType, string> = {
  HIGHLIGHT: '高亮',
  UNDERLINE: '下划线',
  TEXT: '文字批注',
  NOTE: '便签',
  AREA: '区域框选',
  INK: '墨迹',
}

/** 批注来源：本地创建 / Zotero 导入 */
export type AnnotationSource = 'LOCAL' | 'ZOTERO'

/** 批注同步状态（首期只读导入，其余状态为后续写回预留） */
export type AnnotationSyncStatus =
  | 'LOCAL_ONLY'
  | 'SYNCED'
  | 'REMOTE_DELETED'
  | 'SYNC_FAILED'
  | 'CONFLICT'

/** 批注颜色：统一为 hex（#rrggbb），兼容历史枚举名（BLUE / YELLOW / ...） */
export type AnnotationColor = string

/** 选色板条目：solid 用于色块按钮与批注圆点，tint 用于页内高亮底色 */
export interface AnnotationColorOption {
  value: string
  label: string
  solid: string
  tint: string
}

/** 默认色板：九色，value 统一为 hex，顺序即工具条色块顺序 */
export const ANNOTATION_COLORS: AnnotationColorOption[] = [
  { value: '#1971c2', label: '蓝色', solid: '#1971C2', tint: 'rgba(77, 171, 247, 0.32)' },
  { value: '#e03131', label: '红色', solid: '#E03131', tint: 'rgba(255, 107, 107, 0.32)' },
  { value: '#f0b429', label: '黄色', solid: '#F0B429', tint: 'rgba(250, 204, 21, 0.4)' },
  { value: '#2f9e44', label: '绿色', solid: '#2F9E44', tint: 'rgba(81, 207, 102, 0.34)' },
  { value: '#e8590c', label: '橙色', solid: '#E8590C', tint: 'rgba(255, 169, 77, 0.38)' },
  { value: '#d6336c', label: '粉色', solid: '#D6336C', tint: 'rgba(244, 114, 182, 0.32)' },
  { value: '#6741d9', label: '紫色', solid: '#6741D9', tint: 'rgba(151, 117, 250, 0.3)' },
  { value: '#343a40', label: '墨色', solid: '#343A40', tint: 'rgba(33, 37, 41, 0.18)' },
  { value: '#868e96', label: '灰色', solid: '#868E96', tint: 'rgba(134, 142, 150, 0.26)' },
]

/** Zotero 默认五色：用于色板补充与导入批注原色渲染 */
export const ZOTERO_COLORS: AnnotationColorOption[] = [
  { value: '#ffd400', label: 'Zotero 黄', solid: '#FFD400', tint: 'rgba(255, 212, 0, 0.4)' },
  { value: '#ff6666', label: 'Zotero 红', solid: '#FF6666', tint: 'rgba(255, 102, 102, 0.34)' },
  { value: '#5fb236', label: 'Zotero 绿', solid: '#5FB236', tint: 'rgba(95, 178, 54, 0.32)' },
  { value: '#2ea8e5', label: 'Zotero 蓝', solid: '#2EA8E5', tint: 'rgba(46, 168, 229, 0.3)' },
  { value: '#a28ae5', label: 'Zotero 紫', solid: '#A28AE5', tint: 'rgba(162, 138, 229, 0.32)' },
]

/** 弹窗色板：现有九色 + Zotero 默认五色（去重后） */
export const ANNOTATION_PALETTE: AnnotationColorOption[] = [...ANNOTATION_COLORS, ...ZOTERO_COLORS]

/** 历史枚举名到 hex 的兼容映射 */
const LEGACY_COLOR_HEX: Record<string, string> = {
  BLUE: '#1971c2',
  RED: '#e03131',
  YELLOW: '#f0b429',
  GREEN: '#2f9e44',
  ORANGE: '#e8590c',
  PINK: '#d6336c',
  PURPLE: '#6741d9',
  INK: '#343a40',
  GRAY: '#868e96',
}

const HEX_COLOR_PATTERN = /^#[0-9a-fA-F]{6}$/

function hexToRgba(hex: string, alpha: number): string {
  const r = Number.parseInt(hex.slice(1, 3), 16)
  const g = Number.parseInt(hex.slice(3, 5), 16)
  const b = Number.parseInt(hex.slice(5, 7), 16)
  return `rgba(${r}, ${g}, ${b}, ${alpha})`
}

/** 从色板 tint 中提取高亮底色的透明度，用于按批注整体控制透明度，避免重叠矩形叠加变深 */
export function annotationTintAlpha(color: string | null | undefined): number {
  const match = annotationColorOf(color).tint.match(/rgba\(\s*\d+\s*,\s*\d+\s*,\s*\d+\s*,\s*([\d.]+)\s*\)/i)
  const alpha = match ? Number(match[1]) : 0.32
  return Number.isFinite(alpha) ? Math.min(Math.max(alpha, 0), 1) : 0.32
}

/** 颜色解析：支持 hex 与历史枚举名；未知值回落到默认黄色，保证渲染不丢样式 */
export function annotationColorOf(color: string | null | undefined): AnnotationColorOption {
  const raw = (color ?? '').trim()
  const normalized = raw.toLowerCase()
  const matched = ANNOTATION_PALETTE.find((item) => item.value === normalized)
  if (matched) {
    return matched
  }
  const legacyHex = LEGACY_COLOR_HEX[raw.toUpperCase()]
  if (legacyHex) {
    const legacy = ANNOTATION_PALETTE.find((item) => item.value === legacyHex)
    if (legacy) {
      return legacy
    }
  }
  if (HEX_COLOR_PATTERN.test(raw)) {
    return {
      value: normalized,
      label: '自定义色',
      solid: raw,
      tint: hexToRgba(raw, 0.32),
    }
  }
  return ANNOTATION_COLORS[2]
}

/** 归一化矩形：以页宽页高为 1 的相对坐标，与缩放无关 */
export interface NormalizedRect {
  x: number
  y: number
  width: number
  height: number
}

/** 归一化点：墨迹路径使用 */
export interface NormalizedPoint {
  x: number
  y: number
}

/** 批注扩展信息：墨迹路径、中文译文与外部原始 JSON 等 */
export interface AnnotationExtra {
  inkPaths?: NormalizedPoint[][]
  /** 选中原文对应的中文译文，创建批注时一并保存 */
  translation?: string
  [key: string]: unknown
}

/** 页内文本选区：rects 为归一化坐标，供高亮批注复用；锚点字段用于定位失效时的降级匹配 */
export interface PdfTextSelection {
  text: string
  pageNumber: number
  rects: NormalizedRect[]
  prefixText?: string
  suffixText?: string
  pageWidth?: number
  pageHeight?: number
}

/** 阅读器定位到的图谱证据：只在文本层真实匹配时生成高亮 */
export interface PdfEvidenceFocus {
  pageNumber: number
  text: string
  token: string
  sourceKind?: string
  nature?: string
}

/** 批注视图，字段与后端 AnnotationResponse 一一对应 */
export interface PaperAnnotation {
  id: number
  paperId: number
  pageNumber: number
  quote: string | null
  comment: string | null
  color: AnnotationColor
  annotationType: AnnotationType
  source: AnnotationSource
  syncStatus: AnnotationSyncStatus
  tags: string[]
  extra: AnnotationExtra | null
  rects: NormalizedRect[]
  pageWidth: number | null
  pageHeight: number | null
  prefixText: string | null
  suffixText: string | null
  textOffsetStart: number | null
  textOffsetEnd: number | null
  pdfFileHash: string | null
  annotationSortIndex: string | null
  createdAt: string
  updatedAt: string
}

/** 新增批注请求体：pageNumber 必填，rects 用于页内几何（便签/文字批注可为空） */
export interface AnnotationCreatePayload {
  pageNumber: number
  quote?: string | null
  comment?: string | null
  color?: AnnotationColor
  annotationType?: AnnotationType
  rects?: NormalizedRect[]
  tags?: string[]
  extra?: AnnotationExtra
  prefixText?: string | null
  suffixText?: string | null
  textOffsetStart?: number | null
  textOffsetEnd?: number | null
  pdfFileHash?: string | null
  pageWidth?: number | null
  pageHeight?: number | null
  annotationSortIndex?: string | null
}

/** 修改批注请求体：只允许改内容、颜色与标签（Zotero 导入的批注只读） */
export interface AnnotationUpdatePayload {
  comment?: string | null
  color?: AnnotationColor
  tags?: string[]
}

/** 批注列表查询参数 */
export interface AnnotationQuery {
  pageNumber?: number
  type?: AnnotationType
  source?: AnnotationSource
  tag?: string
}

/** 选中文本 AI 动作，与后端 paper-selection 提示词约定一致 */
export type AssistAction = 'EXPLAIN' | 'SUMMARIZE' | 'TRANSLATE' | 'ASK'

/** 阅读器 AI 请求体：ASK 时 question 必填；ASK 且 selectedText 为空字符串表示针对全文提问 */
export interface PaperAssistPayload {
  action: AssistAction
  selectedText: string
  pageNumber?: number
  question?: string
}

/** 选中文本 AI 结果，纯文本 */
export interface PaperAssistResult {
  text: string
}

/** 参考文献自动抽取结果 */
export interface ReferenceExtractionResult {
  createdCount: number
}
