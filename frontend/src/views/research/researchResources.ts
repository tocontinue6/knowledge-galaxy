import {
  createResearchAchievement,
  createResearchDataset,
  createResearchExperiment,
  createResearchIdea,
  createResearchModel,
  deleteResearchAchievement,
  deleteResearchDataset,
  deleteResearchExperiment,
  deleteResearchIdea,
  deleteResearchModel,
  fetchResearchAchievements,
  fetchResearchDatasets,
  fetchResearchExperiments,
  fetchResearchIdeas,
  fetchResearchModels,
  updateResearchAchievement,
  updateResearchDataset,
  updateResearchExperiment,
  updateResearchIdea,
  updateResearchModel,
} from '@/api/research'
import { formatDateTime } from '@/utils/format'
import type { PageResult } from '@/types/api'
import type {
  ResearchAchievementPayload,
  ResearchAchievementStatus,
  ResearchAchievementType,
  ResearchDatasetPayload,
  ResearchExperimentPayload,
  ResearchExperimentStatus,
  ResearchIdeaPayload,
  ResearchIdeaStatus,
  ResearchListQuery,
  ResearchModelPayload,
  ResearchPriority,
  ResearchRecord,
  ResearchResourceKey,
  ResearchVisibility,
} from '@/types/research'

/** 下拉选项：label 为中文文案，value 与后端枚举一致 */
export interface ResearchOption {
  label: string
  value: string
}

/** 标签色调，与 el-tag 的 type 取值一致 */
export type ResearchTagType = 'primary' | 'success' | 'warning' | 'danger' | 'info'

/** 状态列的文案与色调 */
export interface ResearchStatusStyle {
  label: string
  type: ResearchTagType
}

/** 表单字段类型，决定弹窗里的输入控件 */
export type ResearchFieldKind =
  | 'text'
  | 'textarea'
  | 'select'
  | 'number'
  | 'date'
  | 'datetime'
  | 'tags'
  | 'numberList'
  | 'flag'

/** 表单字段配置 */
export interface ResearchField {
  key: string
  label: string
  kind: ResearchFieldKind
  required?: boolean
  maxlength?: number
  rows?: number
  min?: number
  max?: number
  placeholder?: string
  options?: ResearchOption[]
  /** 在双列表单里占满整行 */
  full?: boolean
}

/** 列表列类型，决定单元格渲染方式 */
export type ResearchColumnKind = 'text' | 'status' | 'datetime' | 'date' | 'tags' | 'progress' | 'flag'

/** 列表列配置 */
export interface ResearchColumn {
  key: string
  label: string
  kind: ResearchColumnKind
  width?: number
  minWidth?: number
  statusStyles?: Record<string, ResearchStatusStyle>
}

/**
 * 一类科研资源的完整描述：列表/表单字段、默认值、接口调用与表单回填。
 * 五类资源共用同一套面板与弹窗组件，差异全部收敛在这里。
 */
export interface ResearchResourceConfig {
  key: ResearchResourceKey
  /** 页签名，如「科研想法」 */
  label: string
  /** 单数文案，用于按钮与提示，如「新建科研想法」 */
  singular: string
  /** 列表主标题字段 */
  titleKey: string
  searchPlaceholder: string
  emptyHint: string
  columns: ResearchColumn[]
  fields: ResearchField[]
  defaults: Record<string, unknown>
  list(projectId: number, query: ResearchListQuery): Promise<PageResult<ResearchRecord>>
  create(projectId: number, values: Record<string, unknown>): Promise<ResearchRecord>
  update(id: number, values: Record<string, unknown>): Promise<ResearchRecord>
  remove(id: number): Promise<null>
  toForm(record: ResearchRecord | null): Record<string, unknown>
}

// ---------------------------------------------------------------------------
// 枚举文案与色调
// ---------------------------------------------------------------------------

export const IDEA_STATUS_OPTIONS: ResearchOption[] = [
  { label: '草稿', value: 'DRAFT' },
  { label: '进行中', value: 'IN_PROGRESS' },
  { label: '已验证', value: 'VALIDATED' },
  { label: '已归档', value: 'ARCHIVED' },
]

const IDEA_STATUS_STYLES: Record<string, ResearchStatusStyle> = {
  DRAFT: { label: '草稿', type: 'info' },
  IN_PROGRESS: { label: '进行中', type: 'primary' },
  VALIDATED: { label: '已验证', type: 'success' },
  ARCHIVED: { label: '已归档', type: 'info' },
}

const PRIORITY_OPTIONS: ResearchOption[] = [
  { label: '低', value: 'LOW' },
  { label: '中', value: 'MEDIUM' },
  { label: '高', value: 'HIGH' },
]

const PRIORITY_STYLES: Record<string, ResearchStatusStyle> = {
  LOW: { label: '低', type: 'info' },
  MEDIUM: { label: '中', type: 'warning' },
  HIGH: { label: '高', type: 'danger' },
}

const EXPERIMENT_STATUS_OPTIONS: ResearchOption[] = [
  { label: '计划中', value: 'PLANNED' },
  { label: '进行中', value: 'RUNNING' },
  { label: '已完成', value: 'COMPLETED' },
  { label: '已失败', value: 'FAILED' },
]

const EXPERIMENT_STATUS_STYLES: Record<string, ResearchStatusStyle> = {
  PLANNED: { label: '计划中', type: 'info' },
  RUNNING: { label: '进行中', type: 'primary' },
  COMPLETED: { label: '已完成', type: 'success' },
  FAILED: { label: '已失败', type: 'danger' },
}

const ACHIEVEMENT_TYPE_OPTIONS: ResearchOption[] = [
  { label: '论文', value: 'PAPER' },
  { label: '专利', value: 'PATENT' },
  { label: '竞赛', value: 'COMPETITION' },
  { label: '软件', value: 'SOFTWARE' },
]

const ACHIEVEMENT_TYPE_STYLES: Record<string, ResearchStatusStyle> = {
  PAPER: { label: '论文', type: 'info' },
  PATENT: { label: '专利', type: 'warning' },
  COMPETITION: { label: '竞赛', type: 'primary' },
  SOFTWARE: { label: '软件', type: 'success' },
}

const ACHIEVEMENT_STATUS_OPTIONS: ResearchOption[] = [
  { label: '进行中', value: 'IN_PROGRESS' },
  { label: '已投稿', value: 'SUBMITTED' },
  { label: '已发表', value: 'PUBLISHED' },
  { label: '已达成', value: 'ACHIEVED' },
]

const ACHIEVEMENT_STATUS_STYLES: Record<string, ResearchStatusStyle> = {
  IN_PROGRESS: { label: '进行中', type: 'primary' },
  SUBMITTED: { label: '已投稿', type: 'warning' },
  PUBLISHED: { label: '已发表', type: 'success' },
  ACHIEVED: { label: '已达成', type: 'success' },
}

const VISIBILITY_OPTIONS: ResearchOption[] = [
  { label: '仅项目内', value: 'PRIVATE' },
  { label: '公开', value: 'PUBLIC' },
]

const VISIBILITY_STYLES: Record<string, ResearchStatusStyle> = {
  PRIVATE: { label: '仅项目内', type: 'info' },
  PUBLIC: { label: '公开', type: 'success' },
}

// ---------------------------------------------------------------------------
// 表单值转换：表单模型统一为 loose record，提交前在这里收窄为后端请求体
// ---------------------------------------------------------------------------

function text(value: unknown): string {
  return typeof value === 'string' ? value.trim() : ''
}

function textOrNull(value: unknown): string | null {
  const trimmed = text(value)
  return trimmed === '' ? null : trimmed
}

function numberOrNull(value: unknown): number | null {
  return typeof value === 'number' && Number.isFinite(value) ? value : null
}

function stringList(value: unknown): string[] {
  return Array.isArray(value) ? value.map((item) => String(item)) : []
}

/** ID 列表在表单里以逗号分隔文本录入，提交时解析为数字数组并丢弃非法项 */
function numberList(value: unknown): number[] {
  const parts = Array.isArray(value) ? value.map((item) => String(item)) : String(value ?? '').split(',')
  return parts
    .map((part) => Number(part.trim()))
    .filter((item) => Number.isInteger(item) && item > 0)
}

function idListText(value: unknown): string {
  return Array.isArray(value) ? value.map((item) => String(item)).join(', ') : ''
}

function ideaPayload(values: Record<string, unknown>): ResearchIdeaPayload {
  return {
    title: text(values.title),
    content: text(values.content),
    status: String(values.status || 'DRAFT') as ResearchIdeaStatus,
    priority: String(values.priority || 'MEDIUM') as ResearchPriority,
    progress: numberOrNull(values.progress),
    tags: stringList(values.tags),
    linkedKnowledgeIds: numberList(values.linkedKnowledgeIds),
  }
}

function datasetPayload(values: Record<string, unknown>): ResearchDatasetPayload {
  return {
    name: text(values.name),
    source: textOrNull(values.source),
    description: textOrNull(values.description),
    domain: textOrNull(values.domain),
    scale: textOrNull(values.scale),
    dataType: textOrNull(values.dataType),
    taskType: textOrNull(values.taskType),
    metrics: textOrNull(values.metrics),
    downloadUrl: textOrNull(values.downloadUrl),
    usageTerms: textOrNull(values.usageTerms),
    paperIds: numberList(values.paperIds),
    visibility: String(values.visibility || 'PRIVATE') as ResearchVisibility,
  }
}

function modelPayload(values: Record<string, unknown>): ResearchModelPayload {
  return {
    name: text(values.name),
    category: textOrNull(values.category),
    principle: textOrNull(values.principle),
    architecture: textOrNull(values.architecture),
    pros: textOrNull(values.pros),
    cons: textOrNull(values.cons),
    applicableTasks: textOrNull(values.applicableTasks),
    versions: textOrNull(values.versions),
    experimentResults: textOrNull(values.experimentResults),
    paperIds: numberList(values.paperIds),
    codeUrl: textOrNull(values.codeUrl),
    visibility: String(values.visibility || 'PRIVATE') as ResearchVisibility,
  }
}

function experimentPayload(values: Record<string, unknown>): ResearchExperimentPayload {
  return {
    name: text(values.name),
    objective: textOrNull(values.objective),
    method: textOrNull(values.method),
    modelName: textOrNull(values.modelName),
    datasetName: textOrNull(values.datasetName),
    params: textOrNull(values.params),
    metrics: textOrNull(values.metrics),
    comparisons: textOrNull(values.comparisons),
    ablations: textOrNull(values.ablations),
    resultSummary: textOrNull(values.resultSummary),
    paperId: numberOrNull(values.paperId),
    status: String(values.status || 'PLANNED') as ResearchExperimentStatus,
    startedAt: textOrNull(values.startedAt),
    finishedAt: textOrNull(values.finishedAt),
  }
}

function achievementPayload(values: Record<string, unknown>): ResearchAchievementPayload {
  return {
    title: text(values.title),
    achievementType: String(values.achievementType || 'PAPER') as ResearchAchievementType,
    status: String(values.status || 'IN_PROGRESS') as ResearchAchievementStatus,
    achievedAt: textOrNull(values.achievedAt),
    venue: textOrNull(values.venue),
    authorOrder: textOrNull(values.authorOrder),
    proofUrl: textOrNull(values.proofUrl),
    description: textOrNull(values.description),
    publicVisible: values.publicVisible === 1 ? 1 : 0,
  }
}

/** 用默认值与记录字段生成表单模型，ID 列表字段回填为逗号分隔文本 */
function fillForm(
  defaults: Record<string, unknown>,
  fields: ResearchField[],
  record: ResearchRecord | null,
): Record<string, unknown> {
  const values: Record<string, unknown> = { ...defaults }
  if (!record) {
    return values
  }
  const source = record as unknown as Record<string, unknown>
  fields.forEach((field) => {
    const value = source[field.key]
    if (value === undefined || value === null) {
      return
    }
    values[field.key] = field.kind === 'numberList' ? idListText(value) : value
  })
  return values
}

/** 状态列渲染：命中配置返回文案与色调，未知取值原样展示为中性标签 */
export function resolveStatusStyle(
  styles: Record<string, ResearchStatusStyle> | undefined,
  value: unknown,
): ResearchStatusStyle {
  const key = typeof value === 'string' ? value : ''
  return styles?.[key] ?? { label: key || '—', type: 'info' }
}

/** 下拉字段在详情里展示中文文案，未知取值原样返回 */
export function resolveOptionLabel(options: ResearchOption[] | undefined, value: unknown): string {
  const key = typeof value === 'string' ? value : ''
  return options?.find((option) => option.value === key)?.label ?? (key || '—')
}

/** 列表单元格文本 */
export function columnText(column: ResearchColumn, value: unknown): string {
  if (value === null || value === undefined || value === '') {
    return '—'
  }
  switch (column.kind) {
    case 'status':
      return resolveStatusStyle(column.statusStyles, value).label
    case 'datetime':
      return formatDateTime(String(value))
    case 'date':
      return String(value).slice(0, 10)
    case 'tags': {
      const tags = stringList(value)
      return tags.length ? tags.join('、') : '—'
    }
    case 'progress':
      return `${String(value)}%`
    case 'flag':
      return value === 1 ? '公开' : '不公开'
    default:
      return String(value)
  }
}

/** 详情抽屉字段文本，与列表保持同一套文案规则 */
export function fieldText(field: ResearchField, value: unknown): string {
  if (value === null || value === undefined || value === '') {
    return '—'
  }
  switch (field.kind) {
    case 'select':
      return resolveOptionLabel(field.options, value)
    case 'flag':
      return value === 1 ? '公开' : '不公开'
    case 'numberList': {
      const ids = Array.isArray(value) ? value.map((item) => String(item)) : []
      return ids.length ? ids.join('、') : '—'
    }
    case 'datetime':
      return formatDateTime(String(value))
    case 'date':
      return String(value).slice(0, 10)
    case 'tags': {
      const tags = stringList(value)
      return tags.length ? tags.join('、') : '—'
    }
    default:
      return String(value)
  }
}

// ---------------------------------------------------------------------------
// 五类资源的字段与列配置
// ---------------------------------------------------------------------------

const IDEA_FIELDS: ResearchField[] = [
  { key: 'title', label: '想法标题', kind: 'text', required: true, maxlength: 255, placeholder: '一句话概括研究想法', full: true },
  { key: 'content', label: '想法内容', kind: 'textarea', required: true, maxlength: 20000, rows: 6, placeholder: '描述问题、假设与初步思路', full: true },
  { key: 'status', label: '状态', kind: 'select', options: IDEA_STATUS_OPTIONS },
  { key: 'priority', label: '优先级', kind: 'select', options: PRIORITY_OPTIONS },
  { key: 'progress', label: '进度（%）', kind: 'number', min: 0, max: 100 },
  { key: 'tags', label: '标签', kind: 'tags' },
  { key: 'linkedKnowledgeIds', label: '关联知识 ID', kind: 'numberList', placeholder: '多个 ID 用英文逗号分隔', full: true },
]

const IDEA_DEFAULTS: Record<string, unknown> = {
  title: '',
  content: '',
  status: 'DRAFT',
  priority: 'MEDIUM',
  progress: 0,
  tags: [],
  linkedKnowledgeIds: '',
}

const IDEA_COLUMNS: ResearchColumn[] = [
  { key: 'title', label: '想法标题', kind: 'text', minWidth: 240 },
  { key: 'status', label: '状态', kind: 'status', width: 110, statusStyles: IDEA_STATUS_STYLES },
  { key: 'priority', label: '优先级', kind: 'status', width: 100, statusStyles: PRIORITY_STYLES },
  { key: 'progress', label: '进度', kind: 'progress', width: 100 },
  { key: 'tags', label: '标签', kind: 'tags', minWidth: 160 },
  { key: 'updatedAt', label: '更新时间', kind: 'datetime', width: 170 },
]

const DATASET_FIELDS: ResearchField[] = [
  { key: 'name', label: '数据集名称', kind: 'text', required: true, maxlength: 255, placeholder: '例如：中文科技文献摘要集', full: true },
  { key: 'source', label: '数据来源', kind: 'text', maxlength: 255, placeholder: '例如：期刊官网、公开竞赛' },
  { key: 'domain', label: '领域', kind: 'text', maxlength: 128, placeholder: '例如：自然语言处理' },
  { key: 'scale', label: '规模', kind: 'text', maxlength: 128, placeholder: '例如：12 万条 / 8GB' },
  { key: 'dataType', label: '数据类型', kind: 'text', maxlength: 64, placeholder: '例如：文本、图像' },
  { key: 'taskType', label: '任务类型', kind: 'text', maxlength: 128, placeholder: '例如：文本分类' },
  { key: 'metrics', label: '评价指标', kind: 'text', maxlength: 255, placeholder: '例如：Accuracy、F1' },
  { key: 'visibility', label: '可见范围', kind: 'select', options: VISIBILITY_OPTIONS },
  { key: 'description', label: '数据集描述', kind: 'textarea', rows: 4, placeholder: '数据构成、采集方式与使用注意事项', full: true },
  { key: 'usageTerms', label: '使用条款', kind: 'textarea', rows: 3, placeholder: '授权范围、引用要求等', full: true },
  { key: 'downloadUrl', label: '下载地址', kind: 'text', maxlength: 1000, placeholder: 'https://', full: true },
  { key: 'paperIds', label: '关联文献 ID', kind: 'numberList', placeholder: '多个 ID 用英文逗号分隔', full: true },
]

const DATASET_DEFAULTS: Record<string, unknown> = {
  name: '',
  source: '',
  domain: '',
  scale: '',
  dataType: '',
  taskType: '',
  metrics: '',
  visibility: 'PRIVATE',
  description: '',
  usageTerms: '',
  downloadUrl: '',
  paperIds: '',
}

const DATASET_COLUMNS: ResearchColumn[] = [
  { key: 'name', label: '数据集名称', kind: 'text', minWidth: 220 },
  { key: 'domain', label: '领域', kind: 'text', width: 140 },
  { key: 'dataType', label: '数据类型', kind: 'text', width: 120 },
  { key: 'taskType', label: '任务类型', kind: 'text', minWidth: 160 },
  { key: 'visibility', label: '可见范围', kind: 'status', width: 110, statusStyles: VISIBILITY_STYLES },
  { key: 'updatedAt', label: '更新时间', kind: 'datetime', width: 170 },
]

const MODEL_FIELDS: ResearchField[] = [
  { key: 'name', label: '模型名称', kind: 'text', required: true, maxlength: 255, placeholder: '例如：BERT-base 变体', full: true },
  { key: 'category', label: '类别', kind: 'text', maxlength: 64, placeholder: '例如：预训练语言模型' },
  { key: 'visibility', label: '可见范围', kind: 'select', options: VISIBILITY_OPTIONS },
  { key: 'applicableTasks', label: '适用任务', kind: 'text', maxlength: 500, placeholder: '例如：文本分类、信息抽取', full: true },
  { key: 'principle', label: '基本原理', kind: 'textarea', rows: 3, placeholder: '模型的核心思想与关键机制', full: true },
  { key: 'architecture', label: '网络结构', kind: 'textarea', rows: 3, placeholder: '层次结构、关键模块与参数规模', full: true },
  { key: 'pros', label: '优点', kind: 'textarea', rows: 2, placeholder: '相对优势与适用场景' },
  { key: 'cons', label: '局限', kind: 'textarea', rows: 2, placeholder: '已知短板与风险' },
  { key: 'versions', label: '版本记录', kind: 'textarea', rows: 2, placeholder: '各版本改动与差异', full: true },
  { key: 'experimentResults', label: '实验结果', kind: 'textarea', rows: 3, placeholder: '关键指标与对比结论', full: true },
  { key: 'codeUrl', label: '代码地址', kind: 'text', maxlength: 1000, placeholder: 'https://', full: true },
  { key: 'paperIds', label: '关联文献 ID', kind: 'numberList', placeholder: '多个 ID 用英文逗号分隔', full: true },
]

const MODEL_DEFAULTS: Record<string, unknown> = {
  name: '',
  category: '',
  visibility: 'PRIVATE',
  applicableTasks: '',
  principle: '',
  architecture: '',
  pros: '',
  cons: '',
  versions: '',
  experimentResults: '',
  codeUrl: '',
  paperIds: '',
}

const MODEL_COLUMNS: ResearchColumn[] = [
  { key: 'name', label: '模型名称', kind: 'text', minWidth: 220 },
  { key: 'category', label: '类别', kind: 'text', width: 150 },
  { key: 'applicableTasks', label: '适用任务', kind: 'text', minWidth: 200 },
  { key: 'visibility', label: '可见范围', kind: 'status', width: 110, statusStyles: VISIBILITY_STYLES },
  { key: 'updatedAt', label: '更新时间', kind: 'datetime', width: 170 },
]

const EXPERIMENT_FIELDS: ResearchField[] = [
  { key: 'name', label: '实验名称', kind: 'text', required: true, maxlength: 255, placeholder: '例如：消融对比实验 A', full: true },
  { key: 'status', label: '状态', kind: 'select', options: EXPERIMENT_STATUS_OPTIONS },
  { key: 'modelName', label: '使用模型', kind: 'text', maxlength: 255, placeholder: '模型名称或版本' },
  { key: 'datasetName', label: '使用数据集', kind: 'text', maxlength: 255, placeholder: '数据集名称或版本' },
  { key: 'startedAt', label: '开始时间', kind: 'datetime' },
  { key: 'finishedAt', label: '结束时间', kind: 'datetime' },
  { key: 'objective', label: '实验目标', kind: 'textarea', rows: 2, placeholder: '要验证的假设或结论', full: true },
  { key: 'method', label: '实验方法', kind: 'textarea', rows: 3, placeholder: '流程、数据划分与训练设置', full: true },
  { key: 'params', label: '超参数', kind: 'textarea', rows: 2, placeholder: '学习率、批大小、轮数等', full: true },
  { key: 'metrics', label: '评价指标', kind: 'textarea', rows: 2, placeholder: '指标定义与取值', full: true },
  { key: 'comparisons', label: '对比实验', kind: 'textarea', rows: 2, placeholder: '与基线或其他方法的对比', full: true },
  { key: 'ablations', label: '消融实验', kind: 'textarea', rows: 2, placeholder: '去掉某模块后的表现', full: true },
  { key: 'resultSummary', label: '结论小结', kind: 'textarea', rows: 3, placeholder: '是否支持原假设、后续计划', full: true },
  { key: 'paperId', label: '关联文献 ID', kind: 'number', min: 1, placeholder: '单篇文献 ID' },
]

const EXPERIMENT_DEFAULTS: Record<string, unknown> = {
  name: '',
  status: 'PLANNED',
  modelName: '',
  datasetName: '',
  startedAt: '',
  finishedAt: '',
  objective: '',
  method: '',
  params: '',
  metrics: '',
  comparisons: '',
  ablations: '',
  resultSummary: '',
  paperId: null,
}

const EXPERIMENT_COLUMNS: ResearchColumn[] = [
  { key: 'name', label: '实验名称', kind: 'text', minWidth: 220 },
  { key: 'status', label: '状态', kind: 'status', width: 110, statusStyles: EXPERIMENT_STATUS_STYLES },
  { key: 'modelName', label: '使用模型', kind: 'text', width: 160 },
  { key: 'datasetName', label: '使用数据集', kind: 'text', width: 160 },
  { key: 'startedAt', label: '开始时间', kind: 'datetime', width: 170 },
  { key: 'updatedAt', label: '更新时间', kind: 'datetime', width: 170 },
]

const ACHIEVEMENT_FIELDS: ResearchField[] = [
  { key: 'title', label: '成果标题', kind: 'text', required: true, maxlength: 500, placeholder: '论文、专利或竞赛作品名称', full: true },
  { key: 'achievementType', label: '成果类型', kind: 'select', options: ACHIEVEMENT_TYPE_OPTIONS },
  { key: 'status', label: '成果状态', kind: 'select', options: ACHIEVEMENT_STATUS_OPTIONS },
  { key: 'achievedAt', label: '达成日期', kind: 'date' },
  { key: 'authorOrder', label: '作者顺序', kind: 'text', maxlength: 64, placeholder: '例如：第一作者' },
  { key: 'venue', label: '发表/获奖平台', kind: 'text', maxlength: 255, placeholder: '期刊、会议或赛事名称' },
  { key: 'proofUrl', label: '证明链接', kind: 'text', maxlength: 1000, placeholder: 'https://', full: true },
  { key: 'description', label: '成果说明', kind: 'textarea', rows: 4, placeholder: '成果内容、贡献与影响', full: true },
  { key: 'publicVisible', label: '对外公开', kind: 'flag', full: true },
]

const ACHIEVEMENT_DEFAULTS: Record<string, unknown> = {
  title: '',
  achievementType: 'PAPER',
  status: 'IN_PROGRESS',
  achievedAt: '',
  authorOrder: '',
  venue: '',
  proofUrl: '',
  description: '',
  publicVisible: 0,
}

const ACHIEVEMENT_COLUMNS: ResearchColumn[] = [
  { key: 'title', label: '成果标题', kind: 'text', minWidth: 240 },
  { key: 'achievementType', label: '类型', kind: 'status', width: 100, statusStyles: ACHIEVEMENT_TYPE_STYLES },
  { key: 'status', label: '状态', kind: 'status', width: 110, statusStyles: ACHIEVEMENT_STATUS_STYLES },
  { key: 'achievedAt', label: '达成日期', kind: 'date', width: 120 },
  { key: 'venue', label: '平台', kind: 'text', minWidth: 160 },
  { key: 'publicVisible', label: '公开', kind: 'flag', width: 90 },
]

/** 五类资源按页签顺序排列，工作台与面板组件都从这里取配置 */
export const RESEARCH_RESOURCES: ResearchResourceConfig[] = [
  {
    key: 'ideas',
    label: '科研想法',
    singular: '科研想法',
    titleKey: 'title',
    searchPlaceholder: '搜索想法标题',
    emptyHint: '点击「新建科研想法」记录第一个研究想法',
    columns: IDEA_COLUMNS,
    fields: IDEA_FIELDS,
    defaults: IDEA_DEFAULTS,
    list: fetchResearchIdeas,
    create: (projectId, values) => createResearchIdea(projectId, ideaPayload(values)),
    update: (id, values) => updateResearchIdea(id, ideaPayload(values)),
    remove: deleteResearchIdea,
    toForm: (record) => fillForm(IDEA_DEFAULTS, IDEA_FIELDS, record),
  },
  {
    key: 'datasets',
    label: '数据集',
    singular: '数据集',
    titleKey: 'name',
    searchPlaceholder: '搜索数据集名称',
    emptyHint: '点击「新建数据集」登记第一个可复用数据资产',
    columns: DATASET_COLUMNS,
    fields: DATASET_FIELDS,
    defaults: DATASET_DEFAULTS,
    list: fetchResearchDatasets,
    create: (projectId, values) => createResearchDataset(projectId, datasetPayload(values)),
    update: (id, values) => updateResearchDataset(id, datasetPayload(values)),
    remove: deleteResearchDataset,
    toForm: (record) => fillForm(DATASET_DEFAULTS, DATASET_FIELDS, record),
  },
  {
    key: 'models',
    label: '模型算法',
    singular: '模型算法',
    titleKey: 'name',
    searchPlaceholder: '搜索模型名称',
    emptyHint: '点击「新建模型算法」沉淀第一个方法与实现',
    columns: MODEL_COLUMNS,
    fields: MODEL_FIELDS,
    defaults: MODEL_DEFAULTS,
    list: fetchResearchModels,
    create: (projectId, values) => createResearchModel(projectId, modelPayload(values)),
    update: (id, values) => updateResearchModel(id, modelPayload(values)),
    remove: deleteResearchModel,
    toForm: (record) => fillForm(MODEL_DEFAULTS, MODEL_FIELDS, record),
  },
  {
    key: 'experiments',
    label: '实验记录',
    singular: '实验记录',
    titleKey: 'name',
    searchPlaceholder: '搜索实验名称',
    emptyHint: '点击「新建实验记录」记录第一个实验过程',
    columns: EXPERIMENT_COLUMNS,
    fields: EXPERIMENT_FIELDS,
    defaults: EXPERIMENT_DEFAULTS,
    list: fetchResearchExperiments,
    create: (projectId, values) => createResearchExperiment(projectId, experimentPayload(values)),
    update: (id, values) => updateResearchExperiment(id, experimentPayload(values)),
    remove: deleteResearchExperiment,
    toForm: (record) => fillForm(EXPERIMENT_DEFAULTS, EXPERIMENT_FIELDS, record),
  },
  {
    key: 'achievements',
    label: '科研成果',
    singular: '科研成果',
    titleKey: 'title',
    searchPlaceholder: '搜索成果标题',
    emptyHint: '点击「新建科研成果」登记第一个成果',
    columns: ACHIEVEMENT_COLUMNS,
    fields: ACHIEVEMENT_FIELDS,
    defaults: ACHIEVEMENT_DEFAULTS,
    list: fetchResearchAchievements,
    create: (projectId, values) => createResearchAchievement(projectId, achievementPayload(values)),
    update: (id, values) => updateResearchAchievement(id, achievementPayload(values)),
    remove: deleteResearchAchievement,
    toForm: (record) => fillForm(ACHIEVEMENT_DEFAULTS, ACHIEVEMENT_FIELDS, record),
  },
]
