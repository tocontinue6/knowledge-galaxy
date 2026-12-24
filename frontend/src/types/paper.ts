/** 文献解析状态，与后端 biz_paper.parse_status 取值一致 */
export type PaperParseStatus = 'PENDING' | 'PROCESSING' | 'COMPLETED' | 'FAILED'

/** 文献详情，字段与后端 PaperResponse 一一对应（id 均为数字） */
export interface Paper {
  id: number
  fileId: number
  /** 源文件类型：PDF 用分页阅读器，DOCX 用段落阅读器 */
  fileType: 'PDF' | 'DOCX'
  title: string
  authors: string[]
  abstractText: string | null
  keywords: string[]
  publicationYear: number | null
  journal: string | null
  doi: string | null
  language: string | null
  parseStatus: PaperParseStatus
  pageCount: number | null
  chunkCount: number | null
  metadataSource: string | null
  createdAt: string
}

/** 单页文本，pageNumber 为 PDF 物理页序号（1 起），与阅读器跳转语义一致 */
export interface PaperPage {
  pageNumber: number
  text: string
  charCount: number
}

/** 阅读器目录项，pageNumber 同样是 PDF 物理页序号 */
export interface OutlineItem {
  title: string
  pageNumber: number
  /** 标题层级：1 一级 / 2 二级 / 3 三级，由后端按章节编号推断 */
  level: number
}

/** DOCX 段落：index 为段落序号（1 起），headingPath 为标题路径 */
export interface PaperParagraphItem {
  index: number
  headingPath: string | null
  text: string
}

/** 项目内阅读状态，与后端 biz_project_paper.reading_status 取值一致 */
export type PaperReadingStatus = 'UNREAD' | 'READING' | 'READ'

/** 项目视角的文献条目：文献元数据 + 本项目内的关联属性（id 均为数字） */
export interface ProjectPaperItem {
  linkId: number
  paperId: number
  title: string
  authors: string[]
  publicationYear: number | null
  journal: string | null
  doi: string | null
  parseStatus: PaperParseStatus
  pageCount: number | null
  readingStatus: PaperReadingStatus
  tags: string[]
  isFavorite: boolean
  lastReadPage: number | null
  addedAt: string
  /** 关联文件 ID，为空表示仅元数据文献（无全文） */
  fileId?: number | null
  /** 导入目标文件夹 ID（0=根目录） */
  folderId?: number | null
}

/** 全局文献条目，projectCount 表示该文献关联的项目数 */
export interface GlobalPaperItem {
  id: number
  title: string
  authors: string[]
  publicationYear: number | null
  journal: string | null
  parseStatus: PaperParseStatus
  pageCount: number | null
  projectCount: number
  /** 元数据来源：ZOTERO 表示从 Zotero 导入 */
  metadataSource?: string | null
  createdAt: string
}

/** 项目文献分页查询参数，pageNum 从 1 开始 */
export interface ProjectPaperQuery {
  keyword?: string
  readingStatus?: PaperReadingStatus | ''
  /** 仅看收藏，false 时不传参 */
  favorite?: boolean
  pageNum: number
  pageSize: number
}

/** 全局文献分页查询参数 */
export interface GlobalPaperQuery {
  keyword?: string
  pageNum: number
  pageSize: number
}

/** 知识图谱论文目录：核心论文下的关联文献引用论文 */
export interface PaperDirectoryReferenceItem {
  paperId: number
  title: string
  parseStatus: PaperParseStatus
}

/** 当前研究任务核心论文角色（与论文实体身份分离） */
export interface ProjectCorePaper {
  projectId: number
  paperId: number | null
  title: string | null
  parseStatus: PaperParseStatus | null
}

/** 知识图谱论文目录：核心论文节点及其关联文献 */
export interface PaperDirectoryItem {
  paperId: number
  title: string
  parseStatus: PaperParseStatus
  references: PaperDirectoryReferenceItem[]
}

/** 更新项目内阅读属性请求体，只影响当前项目 */
export interface ProjectPaperUpdatePayload {
  readingStatus?: PaperReadingStatus
  tags?: string[]
  isFavorite?: boolean
  lastReadPage?: number
}

/** 文献元数据更新请求体，修改对所有关联项目生效 */
export interface PaperUpdatePayload {
  title: string
  authors: string[]
  keywords: string[]
  publicationYear: number | null
  journal: string | null
  doi: string | null
  abstractText: string | null
}
