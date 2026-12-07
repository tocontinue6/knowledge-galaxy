/** 摘要状态：COMPLETED 为九字段齐全，PARTIAL 为模型输出不合法时的降级结果 */
export type SummaryStatus = 'COMPLETED' | 'PARTIAL'

/** 摘要证据：字段名 + PDF 物理页序号（1 起）+ 原文片段 */
export interface AnalysisSource {
  field: string
  pageNumber: number
  evidenceText: string
}

/** 结构化摘要内容，字段与后端 literature-summary Prompt 约定一致 */
export interface StructuredSummaryContent {
  researchProblem: string
  method: string
  dataAndMaterials: string
  experiments: string
  results: string
  innovations: string[]
  limitations: string[]
  conclusions: string
  keywords: string[]
  sources: AnalysisSource[]
}

/** 降级摘要内容：模型输出不是合法 JSON 时只保留原文与提示 */
export interface PartialSummaryContent {
  rawText: string
  notice: string
}

export type SummaryContent = StructuredSummaryContent | PartialSummaryContent

/** 摘要响应，content 的具体结构由 status 决定，未生成时接口返回 404 / 40400 */
export interface PaperSummary {
  id: number
  paperId: number
  summaryType: string
  content: SummaryContent | null
  modelName: string | null
  version: number | null
  status: SummaryStatus
  createdAt: string
}

/** 比较结果中单篇文献在某维度下的取值 */
export interface CompareDimensionItem {
  paperId: number
  value: string
}

/** 比较维度：行维度名 + 每篇文献的取值 */
export interface CompareDimension {
  dimension: string
  items: CompareDimensionItem[]
}

/** 比较证据：文献 + 物理页序号 + 原文片段 */
export interface CompareSource {
  paperId: number
  pageNumber: number
  evidenceText: string
}

/** 结构化比较结果 */
export interface StructuredCompareResult {
  dimensions: CompareDimension[]
  summary?: string
  sources?: CompareSource[]
}

/** 降级比较结果 */
export interface PartialCompareResult {
  rawText: string
  notice: string
}

export type CompareResultContent = StructuredCompareResult | PartialCompareResult

/** 比较状态：INSUFFICIENT 表示可比较文献不足 2 篇 */
export type CompareStatus = 'COMPLETED' | 'PARTIAL' | 'INSUFFICIENT'

/** 被排除的文献及原因，需在结果页显式提示 */
export interface ExcludedPaper {
  paperId: number
  reason: string
}

/** 多文献比较响应 */
export interface CompareResult {
  comparedPaperIds: number[]
  excluded: ExcludedPaper[]
  result: CompareResultContent | null
  modelName: string | null
  status: CompareStatus
}

/** 多文献比较请求体：2-4 篇 */
export interface ComparePayload {
  paperIds: number[]
}
