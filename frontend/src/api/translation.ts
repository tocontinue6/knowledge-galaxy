import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type { TranslationItem, TranslationSegment, TranslationStartResult } from '@/types/translation'

/** 按目标语言列出已译版本 */
export function fetchTranslations(paperId: number): Promise<TranslationItem[]> {
  return http.get<TranslationItem[]>(`/v1/papers/${paperId}/translations`)
}

/** 分页读取双语段落，单页上限 200 段 */
export function fetchTranslationSegments(
  paperId: number,
  translationId: number,
  pageNum: number,
  pageSize = 50,
): Promise<PageResult<TranslationSegment>> {
  return http.get<PageResult<TranslationSegment>>(
    `/v1/papers/${paperId}/translations/${translationId}/segments`,
    { pageNum, pageSize },
  )
}

/** 断点续译：从最后完成的段落继续 */
export function resumeTranslation(
  paperId: number,
  translationId: number,
): Promise<TranslationStartResult> {
  return http.post<TranslationStartResult>(
    `/v1/papers/${paperId}/translations/${translationId}/resume`,
  )
}
