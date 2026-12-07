import { raiseApiError, ResultCode } from '@/request/error'
import type {
  CompareDimension,
  CompareResult,
  ExcludedPaper,
  PaperSummary,
  StructuredSummaryContent,
} from '@/types/analysis'
import type { Paper } from '@/types/paper'
import type { TaskItem } from '@/types/task'
import { nowLocalDateTime } from '@/utils/format'
import { getPaperMock } from './paper'
import { createSummaryTaskMock, findLatestSummaryTaskMock } from './task'

/** Mock 模型名，与后端 mock 实现保持同一命名风格 */
const MODEL_NAME = 'mock-deepseek-v4.1-flash'
const MIN_COMPARE_COUNT = 2
const MAX_COMPARE_COUNT = 4
/** 摘要 Mock id 前缀，避免与真实自增 id 语义混淆 */
const SUMMARY_ID_OFFSET = 800000
/** 比较结果的固定维度，真实模型同样至少返回研究问题与数据等基础维度 */
const COMPARE_DIMENSIONS: readonly string[] = ['研究问题', '方法']

/** paperId -> 已生成的摘要与产出它的任务；任务未完成前不写入，保证 GET 在生成中返回 404 */
const summaries = new Map<number, { summary: PaperSummary; taskId: number }>()

/**
 * 摘要内容：九字段齐全并附 2 条证据。
 * 数据与材料用「无法确认」演示契约约定的缺失标记，前端据此做灰色区分。
 */
function buildSummaryContent(paper: Paper): StructuredSummaryContent {
  const secondPage = Math.min(2, paper.pageCount ?? 1)
  return {
    researchProblem: `如何在文献规模持续增长的场景下降低人工阅读与归纳成本，本文以「${paper.title}」为对象给出可复用的结构化流程。`,
    method: '先按物理页抽取文本层，再依据标题模式识别章节，最后按固定长度加重叠切分语义块并与页码绑定。',
    dataAndMaterials: '无法确认：原文未明确给出数据来源与材料清单',
    experiments: '在示例语料上对比不同分块粒度与重叠长度的组合，统计检索命中率与引用核验耗时。',
    results: '分块粒度为 400 至 800 字、重叠 50 至 100 字时，检索命中率与引用可读性取得较好平衡。',
    innovations: ['页级定位直接支撑引用跳转', '结构感知切分减少跨章节语义断裂'],
    limitations: ['示例语料规模有限，结论需在更大数据集上复核', '暂不支持无文本层 PDF'],
    conclusions: '结构化摘要与页级证据结合，可显著降低文献核验成本。',
    keywords: ['文献解析', '结构化摘要', '引用定位'],
    sources: [
      {
        field: 'method',
        pageNumber: 1,
        evidenceText: '系统先把 PDF 按物理页切分并抽取文本层，再依据标题模式识别章节。',
      },
      {
        field: 'results',
        pageNumber: secondPage,
        evidenceText: '分块粒度为 400 至 800 字时，检索命中率与引用可读性取得较好平衡。',
      },
    ],
  }
}

/** 比较表格：行=维度，每篇文献在该维度下各有一个取值 */
function buildCompareDimensions(included: Paper[]): CompareDimension[] {
  return COMPARE_DIMENSIONS.map((dimension) => ({
    dimension,
    items: included.map((paper) => ({
      paperId: paper.id,
      value:
        dimension === '研究问题'
          ? `围绕文献阅读效率与归纳质量，以「${paper.title}」为对象展开`
          : '物理页文本抽取 + 章节识别 + 语义分块，分块与页码绑定',
    })),
  }))
}

/** 发起结构化摘要：未解析完成的文献按业务规则拒绝，重复发起复用进行中的任务 */
export function requestSummaryMock(paperId: number): TaskItem {
  const paper = getPaperMock(paperId)
  if (paper.parseStatus !== 'COMPLETED') {
    raiseApiError(ResultCode.BUSINESS_RULE_VIOLATION, '文献尚未解析完成，暂不能生成摘要', 422)
  }
  return createSummaryTaskMock(paperId)
}

/** 查询最新摘要：任务未完成时按未生成处理，返回 404 / 40400 */
export function getSummaryMock(paperId: number): PaperSummary {
  const paper = getPaperMock(paperId)
  const task = findLatestSummaryTaskMock(paperId)
  if (!task || task.status !== 'COMPLETED') {
    raiseApiError(ResultCode.NOT_FOUND, '该文献还没有生成摘要', 404)
  }
  const cached = summaries.get(paperId)
  // 同一条任务重复查询返回同一份摘要，重新生成时版本号递增
  if (cached && cached.taskId === task.id) {
    return { ...cached.summary }
  }
  const summary: PaperSummary = {
    id: SUMMARY_ID_OFFSET + paperId,
    paperId,
    summaryType: 'STRUCTURED',
    content: buildSummaryContent(paper),
    modelName: MODEL_NAME,
    version: (cached?.summary.version ?? 0) + 1,
    status: 'COMPLETED',
    createdAt: task.finishedAt ?? nowLocalDateTime(),
  }
  summaries.set(paperId, { summary, taskId: task.id })
  return { ...summary }
}

/** 多文献比较：少于 2 篇或多于 4 篇按业务规则拒绝，未解析/不存在计入 excluded */
export function comparePapersMock(data: unknown): CompareResult {
  const payload = (data ?? {}) as { paperIds?: unknown }
  const rawIds = Array.isArray(payload.paperIds) ? payload.paperIds : []
  const distinctIds = [
    ...new Set(
      rawIds
        .map((value) => Number(value))
        .filter((paperId) => Number.isFinite(paperId) && paperId > 0),
    ),
  ]
  if (distinctIds.length < MIN_COMPARE_COUNT) {
    raiseApiError(ResultCode.BUSINESS_RULE_VIOLATION, '至少选择 2 篇文献进行比较', 422)
  }
  if (distinctIds.length > MAX_COMPARE_COUNT) {
    raiseApiError(ResultCode.BUSINESS_RULE_VIOLATION, '一次最多比较 4 篇文献', 422)
  }

  const excluded: ExcludedPaper[] = []
  const included: Paper[] = []
  distinctIds.forEach((paperId) => {
    try {
      const paper = getPaperMock(paperId)
      if (paper.parseStatus !== 'COMPLETED') {
        excluded.push({ paperId, reason: '文献尚未解析完成' })
        return
      }
      included.push(paper)
    } catch {
      excluded.push({ paperId, reason: '无权访问或文献不存在' })
    }
  })

  if (included.length < MIN_COMPARE_COUNT) {
    return {
      comparedPaperIds: included.map((paper) => paper.id),
      excluded,
      result: null,
      modelName: MODEL_NAME,
      status: 'INSUFFICIENT',
    }
  }

  return {
    comparedPaperIds: included.map((paper) => paper.id),
    excluded,
    result: {
      dimensions: buildCompareDimensions(included),
      summary: '所选文献在研究问题与方法上基本同源，差异集中在数据规模与实验设计。',
    },
    modelName: MODEL_NAME,
    status: 'COMPLETED',
  }
}

/** 重置摘要 Mock 数据 */
export function resetAnalysisMock(): void {
  summaries.clear()
}
