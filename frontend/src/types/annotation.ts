/** PDF 批注颜色，与后端 biz_paper_annotation.color 取值一致 */
export type AnnotationColor =
  | 'BLUE'
  | 'GREEN'
  | 'YELLOW'
  | 'ORANGE'
  | 'PINK'
  | 'PURPLE'
  | 'RED'
  | 'INK'
  | 'GRAY'

/** 选色板条目：solid 用于色块按钮与批注圆点，tint 用于页内高亮底色 */
export interface AnnotationColorOption {
  value: AnnotationColor
  label: string
  solid: string
  tint: string
}

/** 七色标注 + 墨色/灰色，顺序即工具条色块顺序 */
export const ANNOTATION_COLORS: AnnotationColorOption[] = [
  { value: 'BLUE', label: '蓝色', solid: '#1971C2', tint: 'rgba(77, 171, 247, 0.32)' },
  { value: 'RED', label: '红色', solid: '#E03131', tint: 'rgba(255, 107, 107, 0.32)' },
  { value: 'YELLOW', label: '黄色', solid: '#F0B429', tint: 'rgba(250, 204, 21, 0.4)' },
  { value: 'GREEN', label: '绿色', solid: '#2F9E44', tint: 'rgba(81, 207, 102, 0.34)' },
  { value: 'ORANGE', label: '橙色', solid: '#E8590C', tint: 'rgba(255, 169, 77, 0.38)' },
  { value: 'PINK', label: '粉色', solid: '#D6336C', tint: 'rgba(244, 114, 182, 0.32)' },
  { value: 'PURPLE', label: '紫色', solid: '#6741D9', tint: 'rgba(151, 117, 250, 0.3)' },
  { value: 'INK', label: '墨色', solid: '#343A40', tint: 'rgba(33, 37, 41, 0.18)' },
  { value: 'GRAY', label: '灰色', solid: '#868E96', tint: 'rgba(134, 142, 150, 0.26)' },
]

/** 颜色未知（历史数据）时回落到墨色，保证渲染不丢样式 */
export function annotationColorOf(color: AnnotationColor | string | null | undefined): AnnotationColorOption {
  return ANNOTATION_COLORS.find((item) => item.value === color) ?? ANNOTATION_COLORS[7]
}

/** 归一化矩形：以页宽页高为 1 的相对坐标，与缩放无关 */
export interface NormalizedRect {
  x: number
  y: number
  width: number
  height: number
}

/** 页内文本选区：rects 为归一化坐标，供高亮批注复用 */
export interface PdfTextSelection {
  text: string
  pageNumber: number
  rects: NormalizedRect[]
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
  rects: NormalizedRect[]
  createdAt: string
  updatedAt: string
}

/** 新增批注请求体：pageNumber 必填，rects 用于页内高亮 */
export interface AnnotationCreatePayload {
  pageNumber: number
  quote?: string | null
  comment?: string | null
  color?: AnnotationColor
  rects: NormalizedRect[]
}

/** 修改批注请求体：只允许改内容与颜色 */
export interface AnnotationUpdatePayload {
  comment?: string | null
  color?: AnnotationColor
}

/** 选中文本 AI 动作，与后端 paper-selection 提示词约定一致 */
export type AssistAction = 'EXPLAIN' | 'SUMMARIZE' | 'TRANSLATE' | 'ASK'

/** 浮动工具条动作：SAVE 表示保存为知识，其余走 AI 面板 */
export type SelectionToolbarAction = 'EXPLAIN' | 'SUMMARIZE' | 'TRANSLATE' | 'SAVE'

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

/** 选中文本保存为知识请求体 */
export interface SelectionKnowledgePayload {
  title?: string
  content: string
  pageNumber?: number
  selectedText: string
}

/** 保存为知识后的最小回执：后端返回知识条目，前端只用到这几项 */
export interface SelectionKnowledgeResult {
  id: number
  title: string
  reviewStatus: string
}

/** 参考文献自动抽取结果 */
export interface ReferenceExtractionResult {
  createdCount: number
}
