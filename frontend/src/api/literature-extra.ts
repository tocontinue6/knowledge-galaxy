import { http } from '@/request/http'
import type {
  CitationFormat,
  CitationResponse,
  IdentifierImportPayload,
  IdentifierImportResult,
  PaperImportPayload,
  PaperImportResult,
  PaperReferenceItem,
  PaperReferencePayload,
  PaperVersionItem,
  PaperVersionPayload,
} from '@/types/literature-extra'

/** 导入文献到项目：同 DOI 或同标题时后端返回 40900，data 中带 duplicatePaperId */
export function importPaperToProject(
  projectId: number,
  payload: PaperImportPayload,
): Promise<PaperImportResult> {
  return http.post<PaperImportResult>(`/v1/projects/${projectId}/papers/import`, payload)
}

/** 按标识符批量导入：支持 DOI / PMID / arXiv / ISBN / ADS，耗时较长单独放宽超时 */
export function importPaperByIdentifiers(
  projectId: number,
  payload: IdentifierImportPayload,
): Promise<IdentifierImportResult> {
  return http.post<IdentifierImportResult>(
    `/v1/projects/${projectId}/papers/identifier-import`,
    payload,
    { timeout: 300000 },
  )
}

/** 生成格式化引用文本 */
export function fetchPaperCitation(
  paperId: number,
  format: CitationFormat,
): Promise<CitationResponse> {
  return http.get<CitationResponse>(`/v1/papers/${paperId}/citation`, { format })
}

/** 引用关系列表 */
export function fetchPaperReferences(paperId: number): Promise<PaperReferenceItem[]> {
  return http.get<PaperReferenceItem[]>(`/v1/papers/${paperId}/references`)
}

/** 新增引用关系 */
export function createPaperReference(
  paperId: number,
  payload: PaperReferencePayload,
): Promise<PaperReferenceItem> {
  return http.post<PaperReferenceItem>(`/v1/papers/${paperId}/references`, payload)
}

/** 删除引用关系（软删除） */
export function deletePaperReference(paperId: number, referenceId: number): Promise<null> {
  return http.delete<null>(`/v1/papers/${paperId}/references/${referenceId}`)
}

/** 版本档案列表 */
export function fetchPaperVersions(paperId: number): Promise<PaperVersionItem[]> {
  return http.get<PaperVersionItem[]>(`/v1/papers/${paperId}/versions`)
}

/** 新增版本档案 */
export function createPaperVersion(
  paperId: number,
  payload: PaperVersionPayload,
): Promise<PaperVersionItem> {
  return http.post<PaperVersionItem>(`/v1/papers/${paperId}/versions`, payload)
}

/** 删除版本档案（软删除） */
export function deletePaperVersion(paperId: number, versionId: number): Promise<null> {
  return http.delete<null>(`/v1/papers/${paperId}/versions/${versionId}`)
}
