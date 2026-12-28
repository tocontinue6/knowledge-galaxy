type Dict = Record<string, unknown>

export interface SingleReportAnnotation {
  pageNumber?: number | null
  quote?: string
  comment?: string
}

export interface SingleReportEvidence {
  pageNumber?: number | null
  evidenceNature?: string
  evidenceText?: string
  reasoning?: string
  section?: string
  evidenceLevel?: string
}

export interface SingleReportPoint {
  title: string
  knowledgeType?: string
  claimNature?: string
  methodNature?: string
  text?: string
  details?: string[]
  evidenceItems?: SingleReportEvidence[]
  children?: SingleReportPoint[]
}

export interface SingleReportSection {
  overview?: string
  points: SingleReportPoint[]
  annotations?: SingleReportAnnotation[]
}

export interface SingleReportContent {
  paperTitle?: string
  graphNotice?: string
  researchBackground: SingleReportSection
  researchMethods: SingleReportSection
  experimentalDesign: SingleReportSection
  paperConclusions: SingleReportSection
  extraAnnotations?: SingleReportAnnotation[]
}

/** 与后端 ATTRIBUTE_LABELS 保持一致：将图谱节点补充属性转为可读中文条目 */
const ATTRIBUTE_LABELS: Record<string, string> = {
  category: '类别',
  analysisBasis: '分析依据',
  evidenceLevel: '证据程度',
  scale: '数据规模',
  dataScale: '数据规模',
  source: '数据来源',
  dataSource: '数据来源',
  annotation: '标注方式',
  annotationLevel: '标注级别',
  realOrSynth: '真实/合成',
  realOrSynthetic: '真实/合成',
  modality: '数据模态',
  domain: '应用领域',
  role: '作用',
  function: '作用',
  purpose: '目的',
  objective: '实验目的',
  inputs: '输入',
  input: '输入',
  outputs: '输出',
  output: '输出',
  upstream: '上游模块',
  downstream: '下游模块',
  experimentRole: '在实验中的作用',
  experimentRoles: '在实验中的作用',
  experimentUsage: '在实验中的作用',
  experimentType: '实验类型',
  setup: '实验设置',
  settings: '实验设置',
  environment: '实验设置',
  findings: '实验发现',
  experimentFindings: '实验发现',
  derivation: '推导依据',
  derivations: '推导依据',
  application: '论文中的应用',
  applications: '论文中的应用',
  parameters: '参数',
  params: '参数',
  dataChanges: '数据变化',
  dataChange: '数据变化',
  formula: '公式',
  formulas: '公式',
  pseudocode: '伪代码',
  pseudoCode: '伪代码',
  complexity: '复杂度',
  steps: '核心步骤',
  algorithmSteps: '核心步骤',
  mechanisms: '关键机制',
  keyMechanisms: '关键机制',
  concepts: '核心概念',
  coreConcepts: '核心概念',
  pipeline: '处理流程',
  process: '处理流程',
}

const SKIPPED_ATTRIBUTE_KEYS = new Set([
  'datasetKeys',
  'metricKeys',
  'methodKeys',
  'upstreamKeys',
  'downstreamKeys',
  'moduleKey',
  'moduleKeys',
  'key',
  'nodeKey',
  'parentKey',
  'composition',
  'workflow',
  'modules',
  'components',
])

const ANNOTATION_STOP_WORDS = new Set([
  '研究', '方法', '实验', '结果', '分析', '论文', '模型', '数据', '提出', '进行',
  '通过', '以及', '我们', '本文', '问题', '相关', '基于', '一种', '可以', '用于',
  '采用', '使用', '其中', '不同', '主要', '这个', '那个', '说明', '表明', '发现',
  '结论', '背景', '设计', '内容', '过程', '方面', '具有', '一个',
  'the', 'and', 'for', 'with', 'that', 'this', 'from', 'are', 'was', 'were',
  'has', 'have', 'been', 'into', 'using',
])

const CJK_PATTERN = /[\u4e00-\u9fa5]/

function isDict(value: unknown): value is Dict {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function asList(value: unknown): unknown[] {
  return Array.isArray(value) ? value : []
}

function asText(value: unknown): string {
  if (typeof value === 'string') {
    return value.trim()
  }
  if (typeof value === 'number' || typeof value === 'boolean') {
    return String(value)
  }
  return ''
}

function emptySection(): SingleReportSection {
  return { points: [] }
}

function emptyContent(): SingleReportContent {
  return {
    researchBackground: emptySection(),
    researchMethods: emptySection(),
    experimentalDesign: emptySection(),
    paperConclusions: emptySection(),
  }
}

function joinDistinctText(summary: string, content: string): string {
  if (summary && content) {
    return content.includes(summary) ? content : `${summary}\n${content}`
  }
  return content || summary
}

function firstText(record: Record<string, unknown>, keys: string[]): string {
  for (const key of keys) {
    const text = formatAttributeValue(record[key])
    if (text) {
      return text
    }
  }
  return ''
}

function attributeLabel(key: string): string {
  const label = ATTRIBUTE_LABELS[key]
  if (label) {
    return label
  }
  return CJK_PATTERN.test(key) ? key : ''
}

function formatAttributeValue(value: unknown): string {
  if (value === null || value === undefined) {
    return ''
  }
  if (typeof value === 'string') {
    return value.trim()
  }
  if (typeof value === 'number' || typeof value === 'boolean') {
    return String(value)
  }
  if (Array.isArray(value)) {
    return value
      .map((item) => formatAttributeValue(item))
      .filter(Boolean)
      .join('；')
  }
  if (isDict(value)) {
    const title = firstText(value, ['title', 'name', 'step', 'label', 'concept', 'operation'])
    const description = firstText(value, [
      'description',
      'detail',
      'content',
      'note',
      'role',
      'purpose',
      'application',
    ])
    if (title && description) {
      return `${title}：${description}`
    }
    if (title) {
      return title
    }
    if (description) {
      return description
    }
    return Object.entries(value)
      .map(([key, item]) => {
        if (SKIPPED_ATTRIBUTE_KEYS.has(key) || key.endsWith('Keys')) {
          return ''
        }
        const label = attributeLabel(key)
        const text = formatAttributeValue(item)
        return label && text ? `${label}：${text}` : ''
      })
      .filter(Boolean)
      .join('；')
  }
  return ''
}

function formatResultRow(row: Record<string, unknown>): string {
  const dataset = firstText(row, ['datasetName'])
  const metric = firstText(row, ['metricName'])
  const method = firstText(row, ['method', 'methodName'])
  const result = firstText(row, ['value', 'score', 'result'])
  const baseline = firstText(row, ['baseline', 'baselineValue'])
  const comparison = firstText(row, ['comparison', 'note'])
  const labels = [dataset, metric].filter(Boolean)
  let line = labels.length ? `${labels.join(' · ')}：` : ''
  line += method || '方法未说明'
  if (result) {
    line += ` 达到 ${result}`
  }
  const extra: string[] = []
  if (baseline) {
    extra.push(`对照 ${baseline}`)
  }
  if (comparison) {
    extra.push(comparison)
  }
  if (extra.length) {
    line += `（${extra.join('；')}）`
  }
  return line
}

function appendResultDetails(details: string[], value: unknown): void {
  if (Array.isArray(value)) {
    for (const item of value) {
      if (isDict(item)) {
        const line = formatResultRow(item)
        if (line) {
          details.push(`关键结果：${line}`)
        }
      } else {
        const text = formatAttributeValue(item)
        if (text) {
          details.push(`关键结果：${text}`)
        }
      }
    }
    return
  }
  const text = formatAttributeValue(value)
  if (text) {
    details.push(`关键结果：${text}`)
  }
}

function formatNodeDetails(attributes: unknown): string[] {
  if (!isDict(attributes)) {
    return []
  }
  const details: string[] = []
  for (const [key, value] of Object.entries(attributes)) {
    if (value === null || value === undefined) {
      continue
    }
    if (SKIPPED_ATTRIBUTE_KEYS.has(key) || key.endsWith('Keys')) {
      continue
    }
    if (key === 'results') {
      appendResultDetails(details, value)
      continue
    }
    const label = attributeLabel(key)
    if (!label) {
      continue
    }
    const text = formatAttributeValue(value)
    if (text) {
      details.push(`${label}：${text}`)
    }
  }
  return details
}

function normalizeEvidence(raw: unknown): SingleReportEvidence[] {
  const list: SingleReportEvidence[] = []
  for (const item of asList(raw)) {
    if (!isDict(item)) {
      continue
    }
    const evidence: SingleReportEvidence = {}
    const page = item.pageNumber
    if (typeof page === 'number' && Number.isFinite(page)) {
      evidence.pageNumber = page
    } else if (typeof page === 'string' && page.trim()) {
      const parsed = Number(page)
      if (Number.isFinite(parsed)) {
        evidence.pageNumber = parsed
      }
    }
    const evidenceNature = asText(item.evidenceNature)
    if (evidenceNature) {
      evidence.evidenceNature = evidenceNature
    }
    const evidenceText = asText(item.evidenceText)
    if (evidenceText) {
      evidence.evidenceText = evidenceText
    }
    const reasoning = asText(item.reasoning)
    if (reasoning) {
      evidence.reasoning = reasoning
    }
    const section = asText(item.section)
    if (section) {
      evidence.section = section
    }
    const evidenceLevel = asText(item.evidenceLevel)
    if (evidenceLevel) {
      evidence.evidenceLevel = evidenceLevel
    }
    if (evidence.evidenceText || evidence.reasoning) {
      list.push(evidence)
    }
  }
  return list
}

function normalizeAnnotations(raw: unknown): SingleReportAnnotation[] {
  const result: SingleReportAnnotation[] = []
  for (const item of asList(raw)) {
    if (!isDict(item)) {
      continue
    }
    const annotation: SingleReportAnnotation = {}
    const page = item.pageNumber
    if (typeof page === 'number' && Number.isFinite(page)) {
      annotation.pageNumber = page
    } else if (typeof page === 'string' && page.trim()) {
      const parsed = Number(page)
      if (Number.isFinite(parsed)) {
        annotation.pageNumber = parsed
      }
    }
    const quote = asText(item.quote)
    if (quote) {
      annotation.quote = quote
    }
    const comment = asText(item.comment)
    if (comment) {
      annotation.comment = comment
    }
    if (annotation.quote || annotation.comment) {
      result.push(annotation)
    }
  }
  return result
}

function normalizePoint(raw: unknown): SingleReportPoint | null {
  if (!isDict(raw)) {
    return null
  }
  const point: SingleReportPoint = { title: asText(raw.title) || '未命名节点' }
  const knowledgeType = asText(raw.knowledgeType)
  if (knowledgeType) {
    point.knowledgeType = knowledgeType
  }
  const claimNature = asText(raw.claimNature)
  if (claimNature) {
    point.claimNature = claimNature
  }
  const methodNature = asText(raw.methodNature)
  if (methodNature) {
    point.methodNature = methodNature
  }
  const text = asText(raw.text) || joinDistinctText(asText(raw.summary), asText(raw.content))
  if (text) {
    point.text = text
  }
  const details = [
    ...asList(raw.details)
      .map((item) => asText(item))
      .filter(Boolean),
  ]
  const attributeDetails = formatNodeDetails(raw.experimentData)
  if (attributeDetails.length) {
    details.push(...attributeDetails)
  }
  if (details.length) {
    point.details = details
  }
  const evidenceItems = normalizeEvidence(raw.evidenceItems)
  if (evidenceItems.length) {
    point.evidenceItems = evidenceItems
  }
  const children = asList(raw.children)
    .map((item) => normalizePoint(item))
    .filter((item): item is SingleReportPoint => item !== null)
  if (children.length) {
    point.children = children
  }
  return point
}

function normalizeSection(raw: unknown): SingleReportSection {
  if (!isDict(raw)) {
    return emptySection()
  }
  const points = asList(raw.points)
    .map((item) => normalizePoint(item))
    .filter((item): item is SingleReportPoint => item !== null)
  const section: SingleReportSection = { points }
  const overview = asText(raw.overview)
  if (overview) {
    section.overview = overview
  }
  const annotations = normalizeAnnotations(raw.annotations)
  if (annotations.length) {
    section.annotations = annotations
  }
  return section
}

function isNewFormat(content: Dict): boolean {
  if (isDict(content.experimentalDesign) || isDict(content.paperConclusions)) {
    return true
  }
  return isDict(content.researchBackground) && Array.isArray(content.researchBackground.points)
}

function normalizeNewFormat(content: Dict): SingleReportContent {
  const result = emptyContent()
  const paperTitle = asText(content.paperTitle)
  if (paperTitle) {
    result.paperTitle = paperTitle
  }
  const graphNotice = asText(content.graphNotice)
  if (graphNotice) {
    result.graphNotice = graphNotice
  }
  result.researchBackground = normalizeSection(content.researchBackground)
  result.researchMethods = normalizeSection(content.researchMethods)
  result.experimentalDesign = normalizeSection(content.experimentalDesign)
  result.paperConclusions = normalizeSection(content.paperConclusions)
  const extra = normalizeAnnotations(content.extraAnnotations)
  if (extra.length) {
    result.extraAnnotations = extra
  }
  return result
}

function deriveOverview(prefix: string, points: SingleReportPoint[]): string | undefined {
  const titles = points
    .map((point) => point.title.trim())
    .filter(Boolean)
    .slice(0, 4)
  if (!titles.length) {
    return undefined
  }
  return `${prefix}${titles.join('、')}${points.length > titles.length ? ' 等。' : '。'}`
}

function buildLegacySection(board: unknown, prefix: string): SingleReportSection {
  const record = isDict(board) ? board : null
  const points = asList(record?.items)
    .map((item) => normalizePoint(item))
    .filter((item): item is SingleReportPoint => item !== null)
  const section: SingleReportSection = { points }
  const overview = asText(record?.boardSummary) || deriveOverview(prefix, points)
  if (overview) {
    section.overview = overview
  }
  return section
}

function tokenize(text: string): Set<string> {
  const tokens = new Set<string>()
  if (!text) {
    return tokens
  }
  const lower = text.toLowerCase()
  for (const match of lower.matchAll(/[a-z0-9]{2,}/g)) {
    const word = match[0]
    if (!ANNOTATION_STOP_WORDS.has(word)) {
      tokens.add(word)
    }
  }
  for (const match of lower.matchAll(/[\u4e00-\u9fa5]+/g)) {
    const run = match[0]
    for (let index = 0; index + 1 < run.length; index += 1) {
      const bigram = run.slice(index, index + 2)
      if (!ANNOTATION_STOP_WORDS.has(bigram)) {
        tokens.add(bigram)
      }
    }
  }
  return tokens
}

function pointSearchText(point: SingleReportPoint): string {
  const parts: string[] = [point.title]
  if (point.text) {
    parts.push(point.text)
  }
  if (point.details?.length) {
    parts.push(...point.details)
  }
  for (const evidence of point.evidenceItems ?? []) {
    if (evidence.evidenceText) {
      parts.push(evidence.evidenceText)
    }
    if (evidence.reasoning) {
      parts.push(evidence.reasoning)
    }
  }
  for (const child of point.children ?? []) {
    parts.push(pointSearchText(child))
  }
  return parts.join(' ')
}

function sectionSearchText(section: SingleReportSection): string {
  const parts: string[] = []
  if (section.overview) {
    parts.push(section.overview)
  }
  for (const point of section.points) {
    parts.push(pointSearchText(point))
  }
  return parts.join(' ')
}

/** 按批注摘录与批注内容同各部分正文的词语重合度，将批注归入最相关的部分 */
function distributeAnnotations(
  sections: SingleReportSection[],
  annotations: SingleReportAnnotation[],
): SingleReportAnnotation[] {
  const tokenSets = sections.map((section) => tokenize(sectionSearchText(section)))
  const extra: SingleReportAnnotation[] = []
  for (const annotation of annotations) {
    const tokens = tokenize(`${annotation.quote ?? ''} ${annotation.comment ?? ''}`)
    let bestIndex = -1
    let bestScore = 0
    tokenSets.forEach((set, index) => {
      let score = 0
      for (const token of tokens) {
        if (set.has(token)) {
          score += 1
        }
      }
      if (score > bestScore) {
        bestScore = score
        bestIndex = index
      }
    })
    if (bestIndex >= 0 && bestScore > 0) {
      const target = sections[bestIndex]
      target.annotations = [...(target.annotations ?? []), annotation]
    } else {
      extra.push(annotation)
    }
  }
  return extra
}

function preprocessLegacyExperimentPoints(board: unknown): {
  designPoints: SingleReportPoint[]
  conclusionPoints: SingleReportPoint[]
  findings: SingleReportPoint[]
} {
  const record = isDict(board) ? board : null
  const designPoints: SingleReportPoint[] = []
  const conclusionPoints: SingleReportPoint[] = []
  const findings: SingleReportPoint[] = []
  for (const raw of asList(record?.items)) {
    const point = normalizePoint(raw)
    if (!point) {
      continue
    }
    const type = point.knowledgeType ?? ''
    if (type === '实验发现') {
      findings.push(point)
      continue
    }
    if (type === '研究结论') {
      conclusionPoints.push(point)
      continue
    }
    if (type === '实验') {
      const childFindings = (point.children ?? []).filter(
        (child) => child.knowledgeType === '实验发现',
      )
      for (const finding of childFindings) {
        findings.push({
          ...finding,
          details: [`所属实验：${point.title}`, ...(finding.details ?? [])],
        })
      }
      const remaining = (point.children ?? []).filter(
        (child) => child.knowledgeType !== '实验发现',
      )
      const designPoint: SingleReportPoint = { ...point }
      if (remaining.length) {
        designPoint.children = remaining
      } else {
        delete designPoint.children
      }
      designPoints.push(designPoint)
      continue
    }
    designPoints.push(point)
  }
  return { designPoints, conclusionPoints, findings }
}

function convertLegacyContent(content: Dict): SingleReportContent {
  const result = emptyContent()
  const paperTitle = asText(content.paperTitle)
  if (paperTitle) {
    result.paperTitle = paperTitle
  }
  const graphInfo = isDict(content.graphInfo) ? content.graphInfo : null
  const graphNotice = asText(graphInfo?.graphNotice) || asText(content.graphNotice)
  if (graphNotice) {
    result.graphNotice = graphNotice
  }

  const background = buildLegacySection(
    content.researchBackground,
    '本节梳理的研究背景与问题主要涉及：',
  )
  const methods = buildLegacySection(content.researchMethods, '本节梳理的研究方法主要包括：')

  const experimentBoard = isDict(content.experimentalResults) ? content.experimentalResults : null
  const { designPoints, conclusionPoints, findings } =
    preprocessLegacyExperimentPoints(experimentBoard)
  const designSection: SingleReportSection = { points: designPoints }
  const designOverview =
    asText(experimentBoard?.boardSummary) ||
    deriveOverview('论文围绕以下实验设计与验证展开：', designPoints)
  if (designOverview) {
    designSection.overview = designOverview
  }

  const limitationBoard = isDict(content.limitationsAndFuture)
    ? content.limitationsAndFuture
    : null
  const limitationPoints = asList(limitationBoard?.items)
    .map((item) => normalizePoint(item))
    .filter((item): item is SingleReportPoint => item !== null)
  const allConclusions = [...conclusionPoints, ...findings, ...limitationPoints]
  const conclusionSection: SingleReportSection = { points: allConclusions }
  const conclusionOverview = deriveOverview(
    '论文的主要结论、实验发现与局限展望包括：',
    allConclusions,
  )
  if (conclusionOverview) {
    conclusionSection.overview = conclusionOverview
  }

  const annotations = normalizeAnnotations(content.annotations)
  const extra = distributeAnnotations(
    [background, methods, designSection, conclusionSection],
    annotations,
  )

  result.researchBackground = background
  result.researchMethods = methods
  result.experimentalDesign = designSection
  result.paperConclusions = conclusionSection
  if (extra.length) {
    result.extraAnnotations = extra
  }
  return result
}

/**
 * 将单篇文献分析报告内容转换为可直接阅读的四部分结构。
 * 新生成的报告已是可读结构，原样规范化返回；早期报告由知识图谱与批注数据整理转换。
 */
export function normalizeSingleReportContent(content: unknown): SingleReportContent {
  if (!isDict(content)) {
    return emptyContent()
  }
  return isNewFormat(content) ? normalizeNewFormat(content) : convertLegacyContent(content)
}
