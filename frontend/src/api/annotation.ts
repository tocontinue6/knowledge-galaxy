import { http } from '@/request/http'
import type {
  AnnotationCreatePayload,
  AnnotationQuery,
  AnnotationUpdatePayload,
  PaperAnnotation,
  PaperAssistPayload,
  PaperAssistResult,
  ReferenceExtractionResult,
  SelectionKnowledgePayload,
  SelectionKnowledgeResult,
} from '@/types/annotation'
import type {
  CitationIntentCorrectPayload,
  CitationIntentHistoryItem,
  CitationIntentResult,
  PaperReferenceItem,
} from '@/types/literature-extra'

/** 批注列表：不传 pageNumber 返回该文献下当前用户的全部批注，可按类型、来源、标签过滤 */
export function fetchPaperAnnotations(
  paperId: number,
  query: AnnotationQuery = {},
): Promise<PaperAnnotation[]> {
  const params: Record<string, unknown> = {}
  if (query.pageNumber) {
    params.pageNumber = query.pageNumber
  }
  if (query.type) {
    params.type = query.type
  }
  if (query.source) {
    params.source = query.source
  }
  if (query.tag) {
    params.tag = query.tag
  }
  return http.get<PaperAnnotation[]>(`/v1/papers/${paperId}/annotations`, params)
}

/** 新增批注（六类：高亮/下划线/文字批注/便签/区域框选/墨迹） */
export function createPaperAnnotation(
  paperId: number,
  payload: AnnotationCreatePayload,
): Promise<PaperAnnotation> {
  return http.post<PaperAnnotation>(`/v1/papers/${paperId}/annotations`, payload)
}

/** 修改批注内容、颜色与标签 */
export function updatePaperAnnotation(
  annotationId: number,
  payload: AnnotationUpdatePayload,
): Promise<PaperAnnotation> {
  return http.put<PaperAnnotation>(`/v1/annotations/${annotationId}`, payload)
}

/** 删除批注（软删除） */
export function deletePaperAnnotation(annotationId: number): Promise<null> {
  return http.delete<null>(`/v1/annotations/${annotationId}`)
}

/** 选中文本 AI 处理（解释 / 总结 / 翻译 / 追问） */
export function assistPaperSelection(
  paperId: number,
  payload: PaperAssistPayload,
): Promise<PaperAssistResult> {
  return http.post<PaperAssistResult>(`/v1/papers/${paperId}/assist`, payload)
}

/** 选中文本保存为项目知识，后端固定创建 PENDING 草稿 */
export function saveSelectionKnowledge(
  projectId: number,
  paperId: number,
  payload: SelectionKnowledgePayload,
): Promise<SelectionKnowledgeResult> {
  return http.post<SelectionKnowledgeResult>(
    `/v1/projects/${projectId}/papers/${paperId}/selection-knowledge`,
    payload,
  )
}

/** 从正文自动抽取参考文献，返回本次新增条数 */
export function extractPaperReferences(paperId: number): Promise<ReferenceExtractionResult> {
  return http.post<ReferenceExtractionResult>(`/v1/papers/${paperId}/references/extract`)
}

/** AI 分析引用目的：每次处理最多 20 条待分析引用 */
export function analyzePaperReferenceIntent(paperId: number): Promise<CitationIntentResult> {
  return http.post<CitationIntentResult>(`/v1/papers/${paperId}/references/analyze`)
}

/** 人工纠错引用意图：记录修改前后历史 */
export function correctPaperReferenceIntent(
  paperId: number,
  referenceId: number,
  payload: CitationIntentCorrectPayload,
): Promise<PaperReferenceItem> {
  return http.put<PaperReferenceItem>(
    `/v1/papers/${paperId}/references/${referenceId}/intent`,
    payload,
  )
}

/** 引用意图纠错历史 */
export function fetchReferenceIntentHistory(
  paperId: number,
  referenceId: number,
): Promise<CitationIntentHistoryItem[]> {
  return http.get<CitationIntentHistoryItem[]>(
    `/v1/papers/${paperId}/references/${referenceId}/history`,
  )
}
