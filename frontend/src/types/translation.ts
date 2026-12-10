/** 全文翻译视图，与后端 TranslationResponse 一致 */
export interface TranslationItem {
  id: number
  paperId: number
  sourceLang: string | null
  targetLang: string
  modelProfileId: number | null
  status: string
  segmentCount: number | null
  translatedCount: number | null
  errorMessage: string | null
  createdAt: string | null
  updatedAt: string | null
}

/** 双语对照段落 */
export interface TranslationSegment {
  id: number
  segmentIndex: number
  pageNumber: number | null
  paragraphIndex: number | null
  sourceText: string
  targetText: string | null
  status: string
}

/** 发起/续译回执 */
export interface TranslationStartResult {
  translationId: number
  runId: number | null
  taskId: number | null
  cached: boolean
  status: string
}
