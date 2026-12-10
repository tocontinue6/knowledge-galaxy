import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type { DocumentLinkItem, DocumentLinkType } from '@/types/documentLink'

/** 文献内链接列表，可按 REFERENCE / DOI / URL 筛选 */
export function fetchDocumentLinks(
  paperId: number,
  query: { linkType?: DocumentLinkType; pageNum: number; pageSize?: number } = { pageNum: 1 },
): Promise<PageResult<DocumentLinkItem>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize ?? 20,
  }
  if (query.linkType) {
    params.linkType = query.linkType
  }
  return http.get<PageResult<DocumentLinkItem>>(`/v1/papers/${paperId}/links`, params)
}
