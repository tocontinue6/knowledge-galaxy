import { raiseApiError, ResultCode } from '@/request/error'
import type { PageResult } from '@/types/api'
import type { FileItem } from '@/types/file'
import type {
  GlobalPaperItem,
  OutlineItem,
  Paper,
  PaperPage,
  PaperReadingStatus,
  PaperUpdatePayload,
  ProjectPaperItem,
  ProjectPaperUpdatePayload,
} from '@/types/paper'
import { nowLocalDateTime } from '@/utils/format'
import { findFileMock, listAllFilesMock } from './file'
import { listAllProjectsMock } from './project'

/**
 * Mock 文献：paperId 与 fileId 故意错开（paperId = 偏移量 + fileId），
 * 避免前端把两个 id 混用却在 Mock 下看不出问题。
 */
const PAPER_ID_OFFSET = 900000

const DEFAULT_PAGE_SIZE = 20
const MAX_PAGE_SIZE = 100
const MAX_TAG_COUNT = 20
const MAX_TAG_LENGTH = 32
const MAX_AUTHOR_COUNT = 50
const MAX_KEYWORD_COUNT = 100
const MAX_TITLE_LENGTH = 500
const MAX_JOURNAL_LENGTH = 255
const MAX_DOI_LENGTH = 128
const MAX_ABSTRACT_LENGTH = 20000

const READING_STATUSES: readonly PaperReadingStatus[] = ['UNREAD', 'READING', 'READ']

/** 固定 3 段正文，按物理页循环填充，保证任意合法页码都有内容 */
const PAGE_TEXTS: readonly string[] = [
  '第一章 研究背景。近年来，科研文献数量快速增长，研究者需要在有限时间内完成阅读、比较与归纳，传统的手工整理方式难以支撑规模化的知识管理。本文围绕文献结构化解析与检索增强生成展开讨论。',
  '第二章 方法设计。系统先把 PDF 按物理页切分并抽取文本层，再依据标题模式识别章节，随后以固定长度加重叠的方式切分语义块，最终把分块与页码、章节绑定，供后续检索与引用定位使用。',
  '第三章 实验结果。在示例语料上，分块粒度为 400 至 800 字、重叠 50 至 100 字时，检索命中率与引用可读性取得较好平衡。页级定位能够直接从引用跳转到原文对应页，显著降低核验成本。',
]

/** paperId -> 文献；fileId -> paperId */
const papers = new Map<number, Paper>()
const fileIndex = new Map<number, number>()

/** 项目-文献关联属性，键为 `${projectId}:${paperId}` */
interface ProjectPaperLink {
  linkId: number
  projectId: number
  paperId: number
  readingStatus: PaperReadingStatus
  tags: string[]
  isFavorite: boolean
  lastReadPage: number | null
  addedAt: string
}

const links = new Map<string, ProjectPaperLink>()
/** 已播种过的项目，保证被解除的关联不会在下次查询时重新生成 */
const seededProjects = new Set<number>()
let linkSeq = 700000

function linkKey(projectId: number, paperId: number): string {
  return `${projectId}:${paperId}`
}

function readNumber(value: unknown, fallback: number): number {
  const parsed = Number(value)
  return Number.isFinite(parsed) ? parsed : fallback
}

function normalizeText(value: string | null | undefined): string | null {
  const text = (value ?? '').trim()
  return text ? text : null
}

function buildPaper(file: FileItem): Paper {
  const pageCount = file.pageCount ?? PAGE_TEXTS.length
  return {
    id: PAPER_ID_OFFSET + file.id,
    fileId: file.id,
    fileType: 'PDF',
    title: file.fileName.replace(/\.pdf$/i, ''),
    authors: ['张明', '李思远'],
    abstractText:
      '本文提出一套面向科研场景的文献解析与阅读流程，覆盖物理页切分、章节识别、语义分块与引用定位。',
    keywords: ['文献解析', '检索增强生成', '引用定位'],
    publicationYear: 2025,
    journal: '示例期刊（Mock 数据）',
    doi: '10.0000/mock.2025.0001',
    language: 'zh',
    parseStatus: 'COMPLETED',
    pageCount,
    chunkCount: 12,
    metadataSource: 'AUTO',
    createdAt: file.createdAt,
  }
}

/** 按文件 id 取文献：文件不存在或未解析完成时与真实后端一致返回 404 / 40400 */
function ensurePaperByFileId(fileId: number): Paper {
  const cachedId = fileIndex.get(fileId)
  if (cachedId) {
    const cached = papers.get(cachedId)
    if (cached) {
      return cached
    }
  }
  const file = findFileMock(fileId)
  if (!file) {
    raiseApiError(ResultCode.NOT_FOUND, '文件不存在或已删除', 404)
  }
  if (file.processStatus !== 'COMPLETED') {
    raiseApiError(ResultCode.NOT_FOUND, '该文件尚未解析为文献', 404)
  }
  const paper = buildPaper(file)
  papers.set(paper.id, paper)
  fileIndex.set(fileId, paper.id)
  return paper
}

/** 取文献原始对象（不复制），供元数据编辑与关联读取使用 */
function requirePaper(paperId: number): Paper {
  const cached = papers.get(paperId)
  if (cached) {
    return cached
  }
  return ensurePaperByFileId(paperId - PAPER_ID_OFFSET)
}

/** 文献详情，paperId 非法时按 404 处理 */
export function getPaperMock(paperId: number): Paper {
  return { ...requirePaper(paperId) }
}

/** 按文件 id 查询文献，未解析完成返回 404 */
export function getPaperByFileMock(fileId: number): Paper {
  return { ...ensurePaperByFileId(fileId) }
}

/** 单页文本，页码为 PDF 物理页序号（1 起），越界返回 400 / 40000 */
export function getPaperPageMock(paperId: number, pageNumber: number): PaperPage {
  const paper = getPaperMock(paperId)
  const total = paper.pageCount ?? 0
  if (pageNumber < 1 || pageNumber > total) {
    raiseApiError(ResultCode.PARAM_INVALID, '页码超出范围', 400)
  }
  const text = PAGE_TEXTS[(pageNumber - 1) % PAGE_TEXTS.length]
  return { pageNumber, text, charCount: text.length }
}

/** 阅读器目录：Mock 给出三级结构，用于验证层级缩进、跳转与高亮 */
export function getPaperOutlineMock(paperId: number): OutlineItem[] {
  getPaperMock(paperId)
  return [
    { title: '1. 研究背景', pageNumber: 1, level: 1 },
    { title: '1.1 问题定义', pageNumber: 1, level: 2 },
    { title: '1.1.1 术语约定', pageNumber: 1, level: 3 },
    { title: '2. 相关工作', pageNumber: 2, level: 1 },
    { title: '2.1 知识图谱构建', pageNumber: 2, level: 2 },
    { title: '3. 方法', pageNumber: 3, level: 1 },
  ]
}

/** 项目下已解析文件对应的文献，保证项目文献与文件 Mock 数据同源 */
function listParsedPapers(projectId: number): Paper[] {
  return listAllFilesMock(projectId)
    .filter((file) => file.processStatus === 'COMPLETED')
    .map((file) => ensurePaperByFileId(file.id))
}

/** 首次访问某项目时按已有文献播种关联属性，后续以 links 中的真实状态为准 */
function seedProjectLinks(projectId: number): void {
  if (seededProjects.has(projectId)) {
    return
  }
  seededProjects.add(projectId)
  listParsedPapers(projectId).forEach((paper, index) => {
    linkSeq += 1
    links.set(linkKey(projectId, paper.id), {
      linkId: linkSeq,
      projectId,
      paperId: paper.id,
      readingStatus: index === 0 ? 'READING' : 'UNREAD',
      tags: index === 0 ? ['核心方法'] : [],
      isFavorite: index === 1,
      lastReadPage: index === 0 ? 2 : null,
      addedAt: paper.createdAt,
    })
  })
}

function toProjectItem(link: ProjectPaperLink, paper: Paper): ProjectPaperItem {
  return {
    linkId: link.linkId,
    paperId: paper.id,
    title: paper.title,
    authors: [...paper.authors],
    publicationYear: paper.publicationYear,
    journal: paper.journal,
    doi: paper.doi,
    parseStatus: paper.parseStatus,
    pageCount: paper.pageCount,
    readingStatus: link.readingStatus,
    tags: [...link.tags],
    isFavorite: link.isFavorite,
    lastReadPage: link.lastReadPage,
    addedAt: link.addedAt,
  }
}

/** 分页查询项目文献：keyword 匹配标题，与后端联表查询条件保持一致 */
export function listProjectPapersMock(
  projectId: number,
  params?: Record<string, unknown>,
): PageResult<ProjectPaperItem> {
  seedProjectLinks(projectId)
  const keyword = typeof params?.keyword === 'string' ? params.keyword.trim().toLowerCase() : ''
  const readingStatus = typeof params?.readingStatus === 'string' ? params.readingStatus : ''
  const favoriteOnly = params?.favorite === true || params?.favorite === 'true'
  const pageNum = Math.max(readNumber(params?.pageNum, 1), 1)
  const pageSize = Math.min(
    Math.max(readNumber(params?.pageSize, DEFAULT_PAGE_SIZE), 1),
    MAX_PAGE_SIZE,
  )

  const filtered = [...links.values()]
    .filter((link) => link.projectId === projectId)
    .filter((link) => !readingStatus || link.readingStatus === readingStatus)
    .filter((link) => !favoriteOnly || link.isFavorite)
    .map((link) => toProjectItem(link, requirePaper(link.paperId)))
    .filter((item) => !keyword || item.title.toLowerCase().includes(keyword))
    .sort((left, right) => right.linkId - left.linkId)

  const start = (pageNum - 1) * pageSize
  return {
    records: filtered.slice(start, start + pageSize),
    total: filtered.length,
    pageNum,
    pageSize,
  }
}

/** 关联文献到项目：重复关联返回 40900 */
export function linkPaperToProjectMock(projectId: number, data: unknown): ProjectPaperItem {
  const payload = (data ?? {}) as { paperId?: number }
  const paperId = Number(payload.paperId)
  if (!Number.isFinite(paperId) || paperId <= 0) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '请选择要关联的文献', 400)
  }
  const paper = requirePaper(paperId)
  seedProjectLinks(projectId)
  const key = linkKey(projectId, paperId)
  if (links.has(key)) {
    raiseApiError(ResultCode.STATE_CONFLICT, '该文献已在当前项目中', 409)
  }

  linkSeq += 1
  const link: ProjectPaperLink = {
    linkId: linkSeq,
    projectId,
    paperId,
    readingStatus: 'UNREAD',
    tags: [],
    isFavorite: false,
    lastReadPage: null,
    addedAt: nowLocalDateTime(),
  }
  links.set(key, link)
  return toProjectItem(link, paper)
}

/** 更新项目内阅读属性：未关联返回 404，状态非法返回 422，标签超限返回 40001 */
export function updateProjectPaperMock(
  projectId: number,
  paperId: number,
  data: unknown,
): ProjectPaperItem {
  seedProjectLinks(projectId)
  const link = links.get(linkKey(projectId, paperId))
  if (!link) {
    raiseApiError(ResultCode.NOT_FOUND, '该文献未关联到当前项目', 404)
  }
  const payload = (data ?? {}) as ProjectPaperUpdatePayload

  if (payload.readingStatus !== undefined) {
    if (!READING_STATUSES.includes(payload.readingStatus)) {
      raiseApiError(
        ResultCode.BUSINESS_RULE_VIOLATION,
        `不支持的阅读状态：${payload.readingStatus}`,
        422,
      )
    }
    link.readingStatus = payload.readingStatus
  }

  if (payload.tags !== undefined) {
    const tags = payload.tags.map((tag) => tag.trim()).filter(Boolean)
    if (tags.length > MAX_TAG_COUNT) {
      raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '标签最多 20 个', 400)
    }
    if (tags.some((tag) => tag.length > MAX_TAG_LENGTH)) {
      raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '单个标签不超过 32 字', 400)
    }
    link.tags = tags
  }

  if (payload.isFavorite !== undefined) {
    link.isFavorite = payload.isFavorite
  }
  if (payload.lastReadPage !== undefined) {
    link.lastReadPage = payload.lastReadPage
  }
  return toProjectItem(link, requirePaper(paperId))
}

/** 解除关联：只删除关联记录，文献本体与其他项目的关联保持不变 */
export function unlinkProjectPaperMock(projectId: number, paperId: number): null {
  seedProjectLinks(projectId)
  const key = linkKey(projectId, paperId)
  if (!links.has(key)) {
    raiseApiError(ResultCode.NOT_FOUND, '该文献未关联到当前项目', 404)
  }
  links.delete(key)
  return null
}

/** 全局文献：按关联关系聚合，projectCount 统计关联的项目数 */
export function listGlobalPapersMock(params?: Record<string, unknown>): PageResult<GlobalPaperItem> {
  const projectIds = new Set(listAllProjectsMock().map((project) => project.id))
  projectIds.forEach((projectId) => seedProjectLinks(projectId))

  const keyword = typeof params?.keyword === 'string' ? params.keyword.trim().toLowerCase() : ''
  const pageNum = Math.max(readNumber(params?.pageNum, 1), 1)
  const pageSize = Math.min(
    Math.max(readNumber(params?.pageSize, DEFAULT_PAGE_SIZE), 1),
    MAX_PAGE_SIZE,
  )

  const projectCounts = new Map<number, number>()
  links.forEach((link) => {
    if (!projectIds.has(link.projectId)) {
      return
    }
    projectCounts.set(link.paperId, (projectCounts.get(link.paperId) ?? 0) + 1)
  })

  const filtered = [...projectCounts.entries()]
    .map(([paperId, projectCount]) => {
      const paper = requirePaper(paperId)
      return {
        id: paper.id,
        title: paper.title,
        authors: [...paper.authors],
        publicationYear: paper.publicationYear,
        journal: paper.journal,
        parseStatus: paper.parseStatus,
        pageCount: paper.pageCount,
        projectCount,
        createdAt: paper.createdAt,
      }
    })
    .filter((item) => !keyword || item.title.toLowerCase().includes(keyword))
    .sort((left, right) => right.id - left.id)

  const start = (pageNum - 1) * pageSize
  return {
    records: filtered.slice(start, start + pageSize),
    total: filtered.length,
    pageNum,
    pageSize,
  }
}

/** 人工修正元数据：校验规则与后端 PaperUpdateRequest 一致 */
export function updatePaperMetadataMock(paperId: number, data: unknown): Paper {
  const paper = requirePaper(paperId)
  const payload = (data ?? {}) as Partial<PaperUpdatePayload>

  const title = (payload.title ?? '').trim()
  if (!title) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '标题不能为空', 400)
  }
  if (title.length > MAX_TITLE_LENGTH) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '标题不能超过 500 字', 400)
  }

  const authors = Array.isArray(payload.authors)
    ? payload.authors.map((author) => author.trim()).filter(Boolean)
    : []
  if (authors.length > MAX_AUTHOR_COUNT) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '作者最多 50 个', 400)
  }

  const keywords = Array.isArray(payload.keywords)
    ? payload.keywords.map((keyword) => keyword.trim()).filter(Boolean)
    : []
  if (keywords.length > MAX_KEYWORD_COUNT) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '关键词最多 100 个', 400)
  }

  const journal = normalizeText(payload.journal)
  if (journal && journal.length > MAX_JOURNAL_LENGTH) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '期刊名不能超过 255 字', 400)
  }
  const doi = normalizeText(payload.doi)
  if (doi && doi.length > MAX_DOI_LENGTH) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, 'DOI 不能超过 128 字', 400)
  }
  const abstractText = normalizeText(payload.abstractText)
  if (abstractText && abstractText.length > MAX_ABSTRACT_LENGTH) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '摘要不能超过 20000 字', 400)
  }

  paper.title = title
  paper.authors = authors
  paper.keywords = keywords
  paper.publicationYear = payload.publicationYear ?? null
  paper.journal = journal
  paper.doi = doi
  paper.abstractText = abstractText
  paper.metadataSource = 'MANUAL'
  return { ...paper, authors: [...paper.authors], keywords: [...paper.keywords] }
}

/** 重置文献 Mock 数据 */
export function resetPaperMock(): void {
  papers.clear()
  fileIndex.clear()
  links.clear()
  seededProjects.clear()
  linkSeq = 700000
}
