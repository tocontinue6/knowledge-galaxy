import { raiseApiError, ResultCode } from '@/request/error'
import type { PageResult } from '@/types/api'
import type {
  KnowledgeCreatePayload,
  KnowledgeItem,
  KnowledgeReviewPayload,
  KnowledgeReviewStatus,
  KnowledgeSource,
  KnowledgeSourceInput,
  KnowledgeType,
  KnowledgeUpdatePayload,
} from '@/types/knowledge'
import type { ProjectPaperItem } from '@/types/paper'
import type { TaskItem } from '@/types/task'
import { nowLocalDateTime } from '@/utils/format'
import { getPaperMock, listProjectPapersMock } from './paper'
import { getProjectMock, listAllProjectsMock } from './project'
import { buildProjectSeedItems } from './knowledgeSeed'
import { createKnowledgeTaskMock, findTaskSnapshotMock } from './task'

const DEFAULT_PAGE_SIZE = 20
const MAX_PAGE_SIZE = 100
const MAX_TAGS = 20
const MAX_TAG_LENGTH = 32
const MAX_TITLE_LENGTH = 255
const MAX_CONTENT_LENGTH = 20000
const MAX_FIELD_LENGTH = 128
const MAX_SOURCE_COUNT = 20
/** 演示用户 id，与 auth Mock 中的演示账号一致，用于审核留痕 */
const CURRENT_USER_ID = 2

const KNOWLEDGE_TYPES: readonly KnowledgeType[] = ['FINDING', 'METHOD', 'DATA', 'CONCEPT']

/** 抽取任务记录：任务完成后由列表查询触发生成候选知识，与摘要 Mock 同一思路 */
interface ExtractionRecord {
  taskId: number
  projectId: number
  paperId: number
  applied: boolean
}

/** 知识条目与来源 id 分开递增，避免两类资源 id 混淆 */
const items = new Map<number, KnowledgeItem>()
const seededProjects = new Set<number>()
const extractions: ExtractionRecord[] = []
let itemSeq = 600000
let sourceSeq = 650000

function readNumber(value: unknown, fallback: number): number {
  const parsed = Number(value)
  return Number.isFinite(parsed) ? parsed : fallback
}

function normalizeText(value: string | null | undefined): string | null {
  const text = (value ?? '').trim()
  return text ? text : null
}

function cloneSource(source: KnowledgeSource): KnowledgeSource {
  return { ...source }
}

/** 列表场景 sources 恒为空数组，与真实契约保持一致 */
function cloneItem(item: KnowledgeItem, withSources: boolean): KnowledgeItem {
  return {
    ...item,
    tags: [...item.tags],
    sources: withSources ? item.sources.map(cloneSource) : [],
  }
}

function requireItem(knowledgeId: number): KnowledgeItem {
  const item = items.get(knowledgeId)
  if (!item) {
    raiseApiError(ResultCode.NOT_FOUND, '知识条目不存在或已删除', 404)
  }
  return item
}

/** 项目内已解析文献，作为可选的来源文献与抽取对象 */
function parsedPapersOfProject(projectId: number): ProjectPaperItem[] {
  return listProjectPapersMock(projectId, { pageNum: 1, pageSize: MAX_PAGE_SIZE }).records.filter(
    (paper) => paper.parseStatus === 'COMPLETED',
  )
}

function buildSources(inputs: KnowledgeSourceInput[]): KnowledgeSource[] {
  return inputs.map((input) => {
    sourceSeq += 1
    return {
      id: sourceSeq,
      paperId: input.paperId,
      chunkId: input.chunkId ?? null,
      pageNumber: input.pageNumber ?? null,
      evidenceText: normalizeText(input.evidenceText),
    }
  })
}

interface ItemSeed {
  projectId: number
  title: string
  content: string
  knowledgeType: KnowledgeType
  sourceType: string
  reviewStatus: KnowledgeReviewStatus
  researchField?: string | null
  tags: string[]
  confidence?: number | null
  reviewNote?: string | null
  reviewedAt?: string | null
  createdAt: string
  updatedAt: string
  sources: KnowledgeSource[]
}

function addItem(seed: ItemSeed): KnowledgeItem {
  itemSeq += 1
  const item: KnowledgeItem = {
    id: itemSeq,
    projectId: seed.projectId,
    title: seed.title,
    content: seed.content,
    knowledgeType: seed.knowledgeType,
    researchField: seed.researchField ?? null,
    sourceType: seed.sourceType,
    reviewStatus: seed.reviewStatus,
    confidence: seed.confidence ?? null,
    tags: [...seed.tags],
    reviewedBy: seed.reviewedAt ? CURRENT_USER_ID : null,
    reviewedAt: seed.reviewedAt ?? null,
    reviewNote: seed.reviewNote ?? null,
    corrected: false,
    correctedBy: null,
    correctedAt: null,
    correctionNote: null,
    createdAt: seed.createdAt,
    updatedAt: seed.updatedAt,
    sources: seed.sources,
  }
  items.set(item.id, item)
  return item
}

/** 首次访问某项目时按已解析文献播种，覆盖待审核、已通过、已驳回三种状态 */
function seedProject(projectId: number): void {
  if (seededProjects.has(projectId)) {
    return
  }
  seededProjects.add(projectId)
  const papers = parsedPapersOfProject(projectId).map((paper) => ({
    paperId: paper.paperId,
    title: paper.title,
  }))
  buildProjectSeedItems(papers).forEach((seed) => {
    addItem({ ...seed, projectId, sources: buildSources(seed.sources) })
  })
}

/** 抽取任务完成后生成候选知识，全部为待审核 */
function generateCandidates(record: ExtractionRecord): void {
  const paper = getPaperMock(record.paperId)
  const pageCount = Math.max(paper.pageCount ?? 3, 1)
  const pageOf = (offset: number): number => Math.min(offset, pageCount)
  const now = nowLocalDateTime()
  const templates: Array<{
    title: string
    content: string
    knowledgeType: KnowledgeType
    pageNumber: number
    evidenceText: string
    confidence: number
  }> = [
    {
      title: `候选发现：${paper.title} 的核心结论`,
      content: `围绕「${paper.title}」的结论性陈述已抽为候选知识，需人工比对原文后决定是否纳入检索范围。`,
      knowledgeType: 'FINDING',
      pageNumber: pageOf(1),
      evidenceText: '模型从首段抽取的结论性句子，审核时请回到原文对应页核对。',
      confidence: 0.84,
    },
    {
      title: `候选方法：${paper.title} 的技术路线`,
      content: '抽取结果记录了文献采用的技术路线与关键步骤，可作为项目方法对比的素材。',
      knowledgeType: 'METHOD',
      pageNumber: pageOf(2),
      evidenceText: '模型从方法章节抽取的流程描述，审核时请核对是否被断章取义。',
      confidence: 0.77,
    },
    {
      title: `候选数据：${paper.title} 的实验材料`,
      content: '抽取结果记录了实验数据来源与材料清单，未在原文明确说明的部分已标注为不确定。',
      knowledgeType: 'DATA',
      pageNumber: pageOf(3),
      evidenceText: '模型从实验章节抽取的材料描述，审核时请确认数据口径。',
      confidence: 0.69,
    },
  ]

  templates.forEach((template) => {
    addItem({
      projectId: record.projectId,
      title: template.title,
      content: template.content,
      knowledgeType: template.knowledgeType,
      sourceType: 'AI_EXTRACTED',
      reviewStatus: 'PENDING',
      confidence: template.confidence,
      tags: ['AI 抽取'],
      createdAt: now,
      updatedAt: now,
      sources: buildSources([
        {
          paperId: record.paperId,
          pageNumber: template.pageNumber,
          evidenceText: template.evidenceText,
        },
      ]),
    })
  })
}

/** 把已完成的抽取任务转换为候选知识，保证前端刷新列表即可看到结果 */
function flushExtractions(): void {
  extractions.forEach((record) => {
    if (record.applied) {
      return
    }
    const task = findTaskSnapshotMock(record.taskId)
    if (!task) {
      record.applied = true
      return
    }
    if (task.status === 'COMPLETED') {
      record.applied = true
      generateCandidates(record)
    } else if (task.status === 'FAILED' || task.status === 'CANCELLED') {
      record.applied = true
    }
  })
}

/** 公共分页与筛选逻辑：projectIds 为空表示不限项目 */
function queryItems(
  projectIds: number[],
  params?: Record<string, unknown>,
): PageResult<KnowledgeItem> {
  flushExtractions()
  const keyword = typeof params?.keyword === 'string' ? params.keyword.trim().toLowerCase() : ''
  const knowledgeType = typeof params?.knowledgeType === 'string' ? params.knowledgeType : ''
  const reviewStatus = typeof params?.reviewStatus === 'string' ? params.reviewStatus : ''
  const pageNum = Math.max(readNumber(params?.pageNum, 1), 1)
  const pageSize = Math.min(
    Math.max(readNumber(params?.pageSize, DEFAULT_PAGE_SIZE), 1),
    MAX_PAGE_SIZE,
  )

  const filtered = [...items.values()]
    .filter((item) => projectIds.length === 0 || projectIds.includes(item.projectId))
    .filter((item) => !knowledgeType || item.knowledgeType === knowledgeType)
    .filter((item) => !reviewStatus || item.reviewStatus === reviewStatus)
    .filter((item) => {
      if (!keyword) {
        return true
      }
      return (
        item.title.toLowerCase().includes(keyword) || item.content.toLowerCase().includes(keyword)
      )
    })
    .sort((left, right) => right.id - left.id)

  const start = (pageNum - 1) * pageSize
  return {
    records: filtered.slice(start, start + pageSize).map((item) => cloneItem(item, false)),
    total: filtered.length,
    pageNum,
    pageSize,
  }
}

/** 项目知识列表 */
export function listProjectKnowledgeMock(
  projectId: number,
  params?: Record<string, unknown>,
): PageResult<KnowledgeItem> {
  getProjectMock(projectId)
  seedProject(projectId)
  return queryItems([projectId], params)
}

/** 全局知识列表：聚合当前用户所有项目，可按 projectId 收窄 */
export function listGlobalKnowledgeMock(params?: Record<string, unknown>): PageResult<KnowledgeItem> {
  const projectIds = listAllProjectsMock().map((project) => project.id)
  projectIds.forEach(seedProject)
  const scopedProjectId = readNumber(params?.projectId, 0)
  if (scopedProjectId > 0) {
    getProjectMock(scopedProjectId)
    return queryItems([scopedProjectId], params)
  }
  return queryItems(projectIds, params)
}

function normalizeType(value: unknown): KnowledgeType {
  if (typeof value !== 'string' || !value.trim()) {
    return 'FINDING'
  }
  const upper = value.trim().toUpperCase()
  const matched = KNOWLEDGE_TYPES.find((type) => type === upper)
  if (!matched) {
    raiseApiError(ResultCode.PARAM_INVALID, `不支持的知识类型：${value}`, 400)
  }
  return matched
}

function normalizeTags(value: string[] | undefined): string[] {
  if (!Array.isArray(value)) {
    return []
  }
  const tags = value.map((tag) => tag.trim()).filter(Boolean)
  if (tags.length > MAX_TAGS) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '标签最多 20 个', 400)
  }
  if (tags.some((tag) => tag.length > MAX_TAG_LENGTH)) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '单个标签不超过 32 字', 400)
  }
  return tags
}

function validateTitle(value: unknown): string {
  const title = typeof value === 'string' ? value.trim() : ''
  if (!title) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '标题不能为空', 400)
  }
  if (title.length > MAX_TITLE_LENGTH) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '标题不能超过 255 字', 400)
  }
  return title
}

function validateContent(value: unknown): string {
  const content = typeof value === 'string' ? value.trim() : ''
  if (!content) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '内容不能为空', 400)
  }
  if (content.length > MAX_CONTENT_LENGTH) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '内容不能超过 20000 字', 400)
  }
  return content
}

function validateResearchField(value: unknown): string | null {
  const field = normalizeText(typeof value === 'string' ? value : null)
  if (field && field.length > MAX_FIELD_LENGTH) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '研究领域不能超过 128 字', 400)
  }
  return field
}

/** 手工创建知识：固定 MANUAL + PENDING，来源文献必须属于当前项目 */
export function createKnowledgeMock(projectId: number, data: unknown): KnowledgeItem {
  getProjectMock(projectId)
  seedProject(projectId)
  const payload = (data ?? {}) as Partial<KnowledgeCreatePayload>
  const title = validateTitle(payload.title)
  const content = validateContent(payload.content)
  const knowledgeType = normalizeType(payload.knowledgeType)
  const researchField = validateResearchField(payload.researchField)
  const tags = normalizeTags(payload.tags)
  const rawSources = Array.isArray(payload.sources) ? payload.sources : []
  if (rawSources.length > MAX_SOURCE_COUNT) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '来源最多 20 条', 400)
  }
  const papers = parsedPapersOfProject(projectId)
  const sources = rawSources.map((input) => {
    const paperId = readNumber(input?.paperId, 0)
    if (paperId <= 0) {
      raiseApiError(ResultCode.PARAM_INVALID, '来源必须指定文献', 400)
    }
    if (!papers.some((paper) => paper.paperId === paperId)) {
      raiseApiError(ResultCode.BUSINESS_RULE_VIOLATION, '来源文献不属于当前项目', 422)
    }
    const pageNumber =
      typeof input?.pageNumber === 'number' && Number.isFinite(input.pageNumber)
        ? input.pageNumber
        : null
    return {
      paperId,
      pageNumber,
      evidenceText: input?.evidenceText ?? null,
    }
  })

  const now = nowLocalDateTime()
  return cloneItem(
    addItem({
      projectId,
      title,
      content,
      knowledgeType,
      sourceType: 'MANUAL',
      reviewStatus: 'PENDING',
      researchField,
      tags,
      createdAt: now,
      updatedAt: now,
      sources: buildSources(sources),
    }),
    true,
  )
}

/** 发起知识抽取任务：文献必须已解析且属于当前项目 */
export function requestKnowledgeExtractionMock(projectId: number, data: unknown): TaskItem {
  getProjectMock(projectId)
  const payload = (data ?? {}) as { paperId?: number }
  const paperId = readNumber(payload.paperId, 0)
  if (paperId <= 0) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '请选择要抽取的文献', 400)
  }
  const paper = getPaperMock(paperId)
  if (paper.parseStatus !== 'COMPLETED') {
    raiseApiError(ResultCode.BUSINESS_RULE_VIOLATION, '文献尚未解析完成，暂不能抽取知识', 422)
  }
  if (!parsedPapersOfProject(projectId).some((item) => item.paperId === paperId)) {
    raiseApiError(ResultCode.BUSINESS_RULE_VIOLATION, '该文献不属于当前项目', 422)
  }
  const task = createKnowledgeTaskMock(projectId, paperId)
  if (!extractions.some((record) => record.taskId === task.id)) {
    extractions.push({ taskId: task.id, projectId, paperId, applied: false })
  }
  return task
}

/** 知识详情，含来源证据 */
export function getKnowledgeMock(knowledgeId: number): KnowledgeItem {
  return cloneItem(requireItem(knowledgeId), true)
}

/** 编辑知识内容，审核状态不在此变更 */
export function updateKnowledgeMock(knowledgeId: number, data: unknown): KnowledgeItem {
  const item = requireItem(knowledgeId)
  const payload = (data ?? {}) as Partial<KnowledgeUpdatePayload>
  item.title = validateTitle(payload.title)
  item.content = validateContent(payload.content)
  item.knowledgeType = normalizeType(payload.knowledgeType)
  item.researchField = validateResearchField(payload.researchField)
  item.tags = normalizeTags(payload.tags)
  item.updatedAt = nowLocalDateTime()
  return cloneItem(item, true)
}

/** 删除知识，来源证据随条目一并失效 */
export function deleteKnowledgeMock(knowledgeId: number): null {
  requireItem(knowledgeId)
  items.delete(knowledgeId)
  return null
}

function applyReview(
  item: KnowledgeItem,
  reviewStatus: KnowledgeReviewStatus,
  note: string | null,
): KnowledgeItem {
  const now = nowLocalDateTime()
  item.reviewStatus = reviewStatus
  item.reviewedBy = CURRENT_USER_ID
  item.reviewedAt = now
  item.reviewNote = note
  item.updatedAt = now
  return cloneItem(item, true)
}

/** 审核通过，note 可空 */
export function approveKnowledgeMock(knowledgeId: number, data: unknown): KnowledgeItem {
  const item = requireItem(knowledgeId)
  const payload = (data ?? {}) as KnowledgeReviewPayload
  return applyReview(item, 'APPROVED', normalizeText(payload.note))
}

/** 审核驳回，原因必填，缺失返回 42200 */
export function rejectKnowledgeMock(knowledgeId: number, data: unknown): KnowledgeItem {
  const item = requireItem(knowledgeId)
  const payload = (data ?? {}) as KnowledgeReviewPayload
  const note = normalizeText(payload.note)
  if (!note) {
    raiseApiError(ResultCode.BUSINESS_RULE_VIOLATION, '驳回必须填写原因', 422)
  }
  return applyReview(item, 'REJECTED', note)
}

/** 知识来源证据列表 */
export function listKnowledgeSourcesMock(knowledgeId: number): KnowledgeSource[] {
  return requireItem(knowledgeId).sources.map(cloneSource)
}

/** 重置知识 Mock 数据 */
export function resetKnowledgeMock(): void {
  items.clear()
  seededProjects.clear()
  extractions.length = 0
  itemSeq = 600000
  sourceSeq = 650000
}
