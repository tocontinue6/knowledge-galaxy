/** PDF 批注颜色，与后端 biz_paper_annotation.color 取值一致 */
export type AnnotationColor = 'INK' | 'GRAY'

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

/** 选中文本 AI 请求体，ASK 时 question 必填 */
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
