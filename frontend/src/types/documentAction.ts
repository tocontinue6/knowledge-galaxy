/** 文档动作类型，与后端 DocumentActionService 约定一致 */
export type DocumentActionType = 'SELECTION_ASK' | 'SUMMARIZE' | 'TRANSLATE' | 'COLLECT_LINKS'

/** 选区：PDF 用页码区间与归一化坐标，docx 用标题路径、段落序号与字符偏移 */
export interface DocumentSelectionPayload {
  /** PDF 必填；DOCX 为空 */
  pageFrom?: number | null
  pageTo?: number | null
  text: string
  /** 归一化矩形 [x, y, width, height] */
  rects?: number[][]
  paragraphIndex?: number | null
  charOffset?: number | null
  titlePath?: string | null
}

export interface DocumentActionPayload {
  projectId: number
  paperId: number
  action: DocumentActionType
  conversationId?: number | null
  modelProfileId?: number | null
  /** 选区动作必填；总结/翻译等整篇动作不需要 */
  selection?: DocumentSelectionPayload
  /** 选区提问的问题；为空时后端使用默认提问 */
  question?: string
  /** 翻译动作必填，例如 zh-CN / en-US */
  targetLang?: string
}

export interface DocumentActionResult {
  runId: number | null
  taskId: number | null
  status: string
  requiresConfirm: boolean
  /** true 表示命中缓存，未新建任务与运行 */
  cached?: boolean
  /** 命中缓存或任务完成后的产物编号（如摘要 id） */
  artifactId?: number | null
}
