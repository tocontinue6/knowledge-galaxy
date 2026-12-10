/** 文献内链接类型，与后端 biz_document_link.link_type 一致 */
export type DocumentLinkType = 'REFERENCE' | 'DOI' | 'URL'

export interface DocumentLinkItem {
  id: number
  paperId: number
  linkType: DocumentLinkType
  url: string | null
  doi: string | null
  title: string | null
  sourcePage: number | null
  rawText: string | null
  createdAt: string | null
}
