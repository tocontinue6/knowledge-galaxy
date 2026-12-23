import type { PaperParseStatus } from './paper'

/** 引用格式，与后端 GET /papers/{id}/citation?format= 取值一致 */
export type CitationFormat = 'GB_T_7714' | 'APA' | 'IEEE'

/** 格式化引用文本 */
export interface CitationResponse {
  text: string
}

/** 文献导入请求体：title 与 doi/url 至少填一项 */
export interface PaperImportPayload {
  title?: string | null
  doi?: string | null
  url?: string | null
  journal?: string | null
  publicationYear?: number | null
  authors?: string[]
}

/** 文献导入结果：新建文献的视图，parseStatus 固定 PENDING */
export interface PaperImportResult {
  paperId: number
  projectId: number
  title: string
  authors: string[]
  publicationYear: number | null
  journal: string | null
  doi: string | null
  parseStatus: PaperParseStatus
}

/** 重复文献提示：后端 40900 响应的 data 部分 */
export interface PaperDuplicateInfo {
  duplicatePaperId: number | null
  duplicateTitle: string | null
}

/** 按标识符批量导入请求体：支持 DOI / PMID / arXiv ID / ISBN / ADS 条码 */
export interface IdentifierImportPayload {
  identifiers: string[]
  folderId?: number | null
}

/** 单个标识符导入结果 */
export interface IdentifierImportItemResult {
  input: string
  identifierType: string
  identifier: string
  status: 'SUCCESS' | 'DUPLICATE' | 'FAILED'
  paperId: number | null
  title: string | null
  authors: string[]
  publicationYear: number | null
  journal: string | null
  doi: string | null
  pdfAvailable: boolean
  fileId: number | null
  duplicatePaperId: number | null
  duplicateTitle: string | null
  message: string | null
}

/** 按标识符批量导入汇总结果 */
export interface IdentifierImportResult {
  results: IdentifierImportItemResult[]
  successCount: number
  duplicateCount: number
  failedCount: number
}

/** 引用意图，与后端 CitationIntentService 支持的取值一致 */
export type CitationIntent =
  | 'BACKGROUND'
  | 'PROBLEM'
  | 'METHOD'
  | 'COMPARISON'
  | 'DATASET'
  | 'SUPPORT'
  | 'CRITIQUE'

/** 引用关系语义，与 citation-intent.md 的 8 类学术关系一致 */
export type CitationRelation =
  | 'BUILDS_ON'
  | 'EXTENDS'
  | 'IMPROVES'
  | 'USES'
  | 'VALIDATES'
  | 'CONTRASTS'
  | 'CRITIQUES'
  | 'NO_CLEAR_RELATION'

/** 文献引用关系，AI 语义分析字段为空表示尚未分析 */
export interface PaperReferenceItem {
  id: number
  citedTitle: string | null
  citedDoi: string | null
  citedYear: number | null
  rawText: string | null
  citationIntent: string | null
  relationType: string | null
  analysisText: string | null
  evidencePage: number | null
  evidenceText: string | null
  confidence: number | null
  analysisStatus: string
  analyzedAt: string | null
  corrected: boolean
  correctedBy: number | null
  correctedAt: string | null
  correctionNote: string | null
  createdAt: string
}

/** 引用意图人工纠错请求 */
export interface CitationIntentCorrectPayload {
  citationIntent: string
  relationType: string | null
  analysisText: string | null
  evidencePage: number | null
  evidenceText: string | null
  confidence: number | null
  note: string | null
}

/** 引用意图纠错历史 */
export interface CitationIntentHistoryItem {
  id: number
  before: Record<string, unknown> | null
  after: Record<string, unknown> | null
  note: string | null
  operatorId: number | null
  operatorName: string
  createdAt: string
}

/** 引用意图分析结果 */
export interface CitationIntentResult {
  analyzed: number
  pending: number
  message: string
}

export const CITATION_INTENT_LABELS: Record<string, string> = {
  BACKGROUND: '研究背景',
  PROBLEM: '问题/空白',
  METHOD: '方法借鉴',
  COMPARISON: '对比',
  DATASET: '数据/基准',
  SUPPORT: '证据支持',
  CRITIQUE: '局限批评',
}

export const CITATION_RELATION_LABELS: Record<string, string> = {
  BUILDS_ON: '基于开展',
  EXTENDS: '扩展',
  IMPROVES: '改进',
  USES: '使用',
  VALIDATES: '验证',
  CONTRASTS: '差异对比',
  CRITIQUES: '明确批评',
  NO_CLEAR_RELATION: '关系不明',
  // 历史数据兼容：旧版本枚举不再写入，仅用于展示
  SUPPORTS: '支持（历史）',
  APPLIES: '应用（历史）',
}

/** 新增引用关系请求体，标题、DOI、原始文本至少填一项 */
export interface PaperReferencePayload {
  citedTitle?: string | null
  citedDoi?: string | null
  citedYear?: number | null
  rawText?: string | null
}

/** 文献版本档案 */
export interface PaperVersionItem {
  id: number
  versionLabel: string
  venue: string | null
  publishedAt: string | null
  note: string | null
  createdAt: string
}

/** 新增版本档案请求体，versionLabel 必填 */
export interface PaperVersionPayload {
  versionLabel: string
  venue?: string | null
  publishedAt?: string | null
  note?: string | null
}
