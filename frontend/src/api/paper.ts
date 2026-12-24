import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type {
  GlobalPaperItem,
  GlobalPaperQuery,
  OutlineItem,
  Paper,
  PaperDirectoryItem,
  PaperPage,
  PaperParagraphItem,
  PaperUpdatePayload,
  ProjectCorePaper,
  ProjectPaperItem,
  ProjectPaperQuery,
  ProjectPaperUpdatePayload,
} from '@/types/paper'

/** 文献详情 */
export function fetchPaper(paperId: number): Promise<Paper> {
  return http.get<Paper>(`/v1/papers/${paperId}`)
}

/** 按文件 id 查询文献：文件未解析完成时后端返回 404 / 40400 */
export function fetchPaperByFile(fileId: number): Promise<Paper> {
  return http.get<Paper>(`/v1/files/${fileId}/paper`)
}

/** 单页文本，pageNumber 为 PDF 物理页序号（1 起） */
export function fetchPaperPage(paperId: number, pageNumber: number): Promise<PaperPage> {
  return http.get<PaperPage>(`/v1/papers/${paperId}/pages/${pageNumber}`)
}

/** 阅读器目录，按章节标题聚合，可能为空数组 */
export function fetchPaperOutline(paperId: number): Promise<OutlineItem[]> {
  return http.get<OutlineItem[]>(`/v1/papers/${paperId}/outline`)
}

/** 下载 PDF 原始二进制，鉴权头由请求层统一注入 */
export function downloadPaperPdf(fileId: number): Promise<ArrayBuffer> {
  return http.download(`/v1/files/${fileId}/download`)
}

/** DOCX 段落列表：段落序号、标题路径与正文，供段落阅读器与选区定位 */
export function fetchPaperParagraphs(paperId: number): Promise<PaperParagraphItem[]> {
  return http.get<PaperParagraphItem[]>(`/v1/papers/${paperId}/paragraphs`)
}

/** 项目文献列表：keyword 匹配标题，favorite 为 true 时只看收藏 */
export function fetchProjectPapers(
  projectId: number,
  query: ProjectPaperQuery,
): Promise<PageResult<ProjectPaperItem>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  const keyword = query.keyword?.trim()
  if (keyword) {
    params.keyword = keyword
  }
  if (query.readingStatus) {
    params.readingStatus = query.readingStatus
  }
  if (query.favorite) {
    params.favorite = true
  }
  return http.get<PageResult<ProjectPaperItem>>(`/v1/projects/${projectId}/papers`, params)
}

/** 当前文件夹下无全文的仅元数据文献（DOI / 标识符导入后尚未获取 PDF） */
export function fetchMetadataOnlyPapers(
  projectId: number,
  folderId: number,
): Promise<ProjectPaperItem[]> {
  return http.get<ProjectPaperItem[]>(`/v1/projects/${projectId}/papers/metadata-only`, {
    folderId,
  })
}

/** 知识图谱论文目录树：核心论文及其关联文献引用论文 */
export function fetchPaperDirectory(projectId: number): Promise<PaperDirectoryItem[]> {
  return http.get<PaperDirectoryItem[]>(`/v1/projects/${projectId}/papers/directory`)
}

/** 获取当前研究任务核心论文角色 */
export function fetchCurrentCorePaper(projectId: number): Promise<ProjectCorePaper> {
  return http.get<ProjectCorePaper>(`/v1/projects/${projectId}/core-paper`)
}

/** 将项目内任意论文设为当前研究任务核心论文（复用已有 PDF、解析、图谱与研究主线） */
export function setCurrentCorePaper(projectId: number, paperId: number): Promise<ProjectCorePaper> {
  return http.post<ProjectCorePaper>(`/v1/projects/${projectId}/core-paper`, { paperId })
}

/** 关联已有文献到项目，重复关联返回 40900 */
export function linkPaperToProject(projectId: number, paperId: number): Promise<ProjectPaperItem> {
  return http.post<ProjectPaperItem>(`/v1/projects/${projectId}/papers`, { paperId })
}

/** 更新项目内阅读状态、标签、收藏与阅读进度 */
export function updateProjectPaper(
  projectId: number,
  paperId: number,
  payload: ProjectPaperUpdatePayload,
): Promise<ProjectPaperItem> {
  return http.put<ProjectPaperItem>(`/v1/projects/${projectId}/papers/${paperId}`, payload)
}

/** 解除项目与文献的关联，仅解除关联，不删除文献本体 */
export function unlinkProjectPaper(projectId: number, paperId: number): Promise<null> {
  return http.delete<null>(`/v1/projects/${projectId}/papers/${paperId}`)
}

/** 全局文献列表，只返回当前用户有权限的文献 */
export function fetchGlobalPapers(query: GlobalPaperQuery): Promise<PageResult<GlobalPaperItem>> {
  const params: Record<string, unknown> = {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  const keyword = query.keyword?.trim()
  if (keyword) {
    params.keyword = keyword
  }
  return http.get<PageResult<GlobalPaperItem>>('/v1/papers', params)
}

/** 人工修正文献元数据，修改对所有关联项目生效 */
export function updatePaper(paperId: number, payload: PaperUpdatePayload): Promise<Paper> {
  return http.put<Paper>(`/v1/papers/${paperId}`, payload)
}
