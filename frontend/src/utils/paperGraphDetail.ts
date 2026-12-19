/**
 * 单篇论文知识图谱阶段 6：按知识类型构建差异化详情模型。
 * 所有内容都来自真实图谱节点、受控属性与语义关联；引用关系不明确时保留空状态或明确标记，不猜测补全。
 */
import type {
  PaperGraphDetail,
  PaperGraphEvidenceItem,
  PaperGraphNodeItem,
  PaperGraphRelationItem,
} from '@/types/paperGraph'
import {
  getPaperGraphRelation,
  paperGraphExperimentLayer,
  paperGraphKnowledgeTypeLabel,
  type PaperGraphExperimentLayerDefinition,
} from './paperGraph'

export type PaperGraphDetailKind =
  | 'model'
  | 'module'
  | 'algorithm'
  | 'theory'
  | 'data'
  | 'experiment'
  | 'finding'
  | 'conclusion'
  | 'generic'

export interface DetailNodeRef {
  nodeId: number | null
  title: string
  typeLabel: string
  note?: string
}

export interface NamedEntry {
  title: string
  description: string
}

export interface DetailAttributeItem {
  label: string
  value: string
}

export interface ChildGroup {
  key: string
  label: string
  items: PaperGraphNodeItem[]
}

export interface ExperimentResultRow {
  datasetLabel: string
  datasetNodeId: number | null
  metricLabel: string
  metricNodeId: number | null
  method: string
  value: string
  baseline: string
  comparison: string
  evidencePage: number | null
}

export interface ExperimentVerification {
  experimentId: number
  experimentTitle: string
  labels: string[]
  descriptions: string[]
  evidenceTexts: string[]
  direct: boolean
  inheritedFrom: string
  experimentType: string
  purpose: string
  findingSummary: string
  resultSummaries: string[]
}

export interface ModelCompositionItem {
  key: string
  title: string
  role: string
  nodeId: number | null
}

export interface ModelWorkflowStep {
  order: number
  step: string
  description: string
  moduleTitle: string
  moduleId: number | null
}

export interface ModelDetail {
  inputs: string
  outputs: string
  modules: DetailNodeRef[]
  composition: ModelCompositionItem[]
  workflow: ModelWorkflowStep[]
  verifications: ExperimentVerification[]
}

export interface ModuleDetail {
  parentModel: DetailNodeRef | null
  role: string
  inputs: string
  outputs: string
  description: string
  upstream: DetailNodeRef[]
  downstream: DetailNodeRef[]
  experimentRole: string
  verifications: ExperimentVerification[]
}

export interface AlgorithmDetail {
  steps: NamedEntry[]
  stepNodes: DetailNodeRef[]
  mechanisms: NamedEntry[]
  mechanismNodes: DetailNodeRef[]
  formula: string
  pseudocode: string
  complexity: string
}

export interface TheoryDetail {
  concepts: NamedEntry[]
  conceptNodes: DetailNodeRef[]
  derivation: NamedEntry[]
  applications: NamedEntry[]
  applicationNodes: DetailNodeRef[]
}

export interface DataProcessingDetail {
  pipeline: NamedEntry[]
  operationNodes: DetailNodeRef[]
  parameters: NamedEntry[]
  dataChanges: NamedEntry[]
}

export interface ExperimentDetail {
  experimentType: string
  purpose: string
  setup: string
  results: ExperimentResultRow[]
  datasets: DetailNodeRef[]
  metrics: DetailNodeRef[]
  methods: DetailNodeRef[]
  findingsText: string
  findingNodes: DetailNodeRef[]
  linkedConclusions: DetailNodeRef[]
  boardConclusions: DetailNodeRef[]
}

export interface ExperimentContext {
  experimentId: number
  experimentTitle: string
}

export interface PaperGraphNodeDetail {
  kind: PaperGraphDetailKind
  typeLabel: string
  layer: PaperGraphExperimentLayerDefinition | null
  childGroups: ChildGroup[]
  attributes: DetailAttributeItem[]
  model?: ModelDetail
  module?: ModuleDetail
  algorithm?: AlgorithmDetail
  theory?: TheoryDetail
  data?: DataProcessingDetail
  experiment?: ExperimentDetail
  experimentContext: ExperimentContext | null
  verifications: ExperimentVerification[]
}

interface ModelStructure {
  composition: ModelCompositionItem[]
  workflow: ModelWorkflowStep[]
  modules: DetailNodeRef[]
}

const METHOD_FAMILY_TYPES = new Set([
  'MODEL',
  'MODEL_MODULE',
  'METHOD',
  'ALGORITHM',
  'DATA_PROCESSING',
  'EXISTING_METHOD',
  'IMPROVEMENT',
])

const CHILD_GROUP_ORDER: Record<string, { key: string; label: string; order: number }> = {
  EXPERIMENT: { key: 'experiment-record', label: '实验记录', order: 10 },
  FINDING: { key: 'experiment-finding', label: '实验发现', order: 20 },
  CONCLUSION: { key: 'research-conclusion', label: '研究结论', order: 30 },
  DATASET: { key: 'dataset', label: '数据集', order: 40 },
  METRIC: { key: 'metric', label: '评价指标', order: 50 },
  MODEL_MODULE: { key: 'model-module', label: '组成模块', order: 60 },
  ALGORITHM_STEP: { key: 'algorithm-step', label: '核心步骤', order: 70 },
  MECHANISM: { key: 'mechanism', label: '关键机制', order: 80 },
  CONCEPT: { key: 'concept', label: '核心概念', order: 90 },
  THEORY_APPLICATION: { key: 'theory-application', label: '理论应用', order: 100 },
  DATA_OPERATION: { key: 'data-operation', label: '处理操作', order: 110 },
}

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
  inputs: '输入',
  outputs: '输出',
  upstream: '上游模块',
  downstream: '下游模块',
  upstreamKeys: '上游模块',
  downstreamKeys: '下游模块',
  upstreamModules: '上游模块',
  downstreamModules: '下游模块',
  experimentRole: '在实验中的作用',
  experimentRoles: '在实验中的作用',
  experimentUsage: '在实验中的作用',
  experimentType: '实验类型',
  setup: '实验设置',
  findings: '实验发现',
  experimentFindings: '实验发现',
  derivation: '推导依据',
  application: '论文中的应用',
  applications: '论文中的应用',
  parameters: '参数',
  params: '参数',
  dataChanges: '数据变化',
  dataChange: '数据变化',
  formula: '公式',
  formulas: '公式',
  pseudocode: '伪代码',
  complexity: '复杂度',
  steps: '核心步骤',
  mechanisms: '关键机制',
  concepts: '核心概念',
  pipeline: '处理流程',
  composition: '组成结构',
  workflow: '工作流程',
  modules: '组成模块',
  components: '组成模块',
  datasetKeys: '数据集引用',
  metricKeys: '评价指标引用',
  methodKeys: '方法 / 模型引用',
  results: '结果数值',
}

function asRecord(value: unknown): Record<string, unknown> | null {
  if (value !== null && typeof value === 'object' && !Array.isArray(value)) {
    return value as Record<string, unknown>
  }
  return null
}

function asArray(value: unknown): unknown[] {
  if (Array.isArray(value)) {
    return value
  }
  return value === null || value === undefined || value === '' ? [] : [value]
}

function scalarText(value: unknown): string {
  if (value === null || value === undefined) {
    return ''
  }
  if (typeof value === 'string') {
    return value.trim()
  }
  if (typeof value === 'number' || typeof value === 'boolean') {
    return String(value)
  }
  return ''
}

function displayValue(value: unknown): string {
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
      .map((item) => displayValue(item))
      .filter((item) => item.length > 0)
      .join('、')
  }
  const record = asRecord(value)
  if (!record) {
    return ''
  }
  return Object.entries(record)
    .map(([key, item]) => {
      const text = displayValue(item)
      return text ? `${ATTRIBUTE_LABELS[key] ?? key}：${text}` : ''
    })
    .filter((item) => item.length > 0)
    .join('；')
}

function firstText(attributes: Record<string, unknown>, keys: string[]): string {
  for (const key of keys) {
    const text = displayValue(attributes[key])
    if (text) {
      return text
    }
  }
  return ''
}

function entryTitle(record: Record<string, unknown>): string {
  return (
    scalarText(record.title) ||
    scalarText(record.name) ||
    scalarText(record.step) ||
    scalarText(record.label) ||
    scalarText(record.concept) ||
    scalarText(record.operation) ||
    scalarText(record.moduleTitle) ||
    scalarText(record.moduleName)
  )
}

function entriesFromValue(value: unknown, withOrder = false): NamedEntry[] {
  const list = Array.isArray(value) ? value : value === null || value === undefined ? [] : [value]
  const entries: NamedEntry[] = []
  for (const raw of list) {
    const text = scalarText(raw)
    if (text) {
      entries.push({ title: text, description: '' })
      continue
    }
    const record = asRecord(raw)
    if (!record) {
      continue
    }
    let title = entryTitle(record)
    const description =
      scalarText(record.description) ||
      scalarText(record.detail) ||
      scalarText(record.content) ||
      scalarText(record.role) ||
      scalarText(record.purpose) ||
      scalarText(record.note)
    const order = Number(record.order ?? record.index ?? record.seq)
    if (withOrder && Number.isFinite(order) && order > 0 && title && !title.startsWith(`${order}`)) {
      title = `${order}. ${title}`
    }
    if (!title) {
      title = description
    }
    if (!title && !description) {
      continue
    }
    entries.push({
      title,
      description: description && description !== title ? description : '',
    })
  }
  return entries
}

export function buildChildGroups(children: PaperGraphNodeItem[]): ChildGroup[] {
  const groups = new Map<string, { key: string; label: string; order: number; items: PaperGraphNodeItem[] }>()
  children.forEach((child, index) => {
    const normalized = (child.knowledgeType ?? '').toUpperCase()
    const known = CHILD_GROUP_ORDER[normalized]
    const key = known ? known.key : `type-${normalized || 'unknown'}`
    const label = known ? known.label : paperGraphKnowledgeTypeLabel(normalized)
    let group = groups.get(key)
    if (!group) {
      group = {
        key,
        label,
        order: known ? known.order : 200 + index,
        items: [],
      }
      groups.set(key, group)
    }
    group.items.push(child)
  })
  return [...groups.values()]
    .sort((left, right) => left.order - right.order)
    .map((group) => ({ key: group.key, label: group.label, items: group.items }))
}

function buildExtraAttributes(
  attributes: Record<string, unknown>,
  excludeKeys: string[],
): DetailAttributeItem[] {
  const excluded = new Set(excludeKeys)
  const items: DetailAttributeItem[] = []
  for (const [key, value] of Object.entries(attributes)) {
    if (excluded.has(key)) {
      continue
    }
    const text = displayValue(value)
    if (!text) {
      continue
    }
    items.push({ label: ATTRIBUTE_LABELS[key] ?? key, value: text })
  }
  return items
}

function buildGraphIndex(graph: PaperGraphDetail | null) {
  const nodes = graph?.nodes ?? []
  const byId = new Map<number, PaperGraphNodeItem>()
  const childrenByParent = new Map<number, PaperGraphNodeItem[]>()
  for (const node of [...nodes].sort((left, right) => {
    const orderDiff = (left.sortOrder ?? 0) - (right.sortOrder ?? 0)
    return orderDiff !== 0 ? orderDiff : left.id - right.id
  })) {
    byId.set(node.id, node)
    if (node.parentId !== null && node.parentId !== undefined) {
      const siblings = childrenByParent.get(node.parentId) ?? []
      siblings.push(node)
      childrenByParent.set(node.parentId, siblings)
    }
  }
  const semanticRelations = (graph?.relations ?? []).filter(
    (relation) => relation.relationKind === 'SEMANTIC',
  )
  const evidence = graph?.evidence ?? []
  return { graph, nodes, byId, childrenByParent, semanticRelations, evidence }
}

type GraphIndex = ReturnType<typeof buildGraphIndex>

function toRef(node: PaperGraphNodeItem, note?: string): DetailNodeRef {
  return {
    nodeId: node.id,
    title: node.title,
    typeLabel: paperGraphKnowledgeTypeLabel(node.knowledgeType),
    note,
  }
}

function syntheticRef(title: string, note?: string): DetailNodeRef {
  return { nodeId: null, title, typeLabel: '', note }
}

function childrenOf(index: GraphIndex, nodeId: number): PaperGraphNodeItem[] {
  return index.childrenByParent.get(nodeId) ?? []
}

function evidenceForRelation(index: GraphIndex, relationId: number): string[] {
  return index.evidence
    .filter((item: PaperGraphEvidenceItem) => item.relationId === relationId)
    .map((item) => item.evidenceText?.trim() ?? '')
    .filter((text) => text.length > 0)
}

function relationLabel(relation: PaperGraphRelationItem): string {
  return (
    relation.label ||
    getPaperGraphRelation(relation.relationType)?.label ||
    relation.relationType ||
    '语义关联'
  )
}

function entryKey(raw: unknown): string {
  const text = scalarText(raw)
  if (text) {
    return text
  }
  const record = asRecord(raw)
  if (!record) {
    return ''
  }
  return (
    scalarText(record.moduleKey) ||
    scalarText(record.moduleId) ||
    scalarText(record.module) ||
    scalarText(record.key) ||
    scalarText(record.nodeKey) ||
    scalarText(record.id) ||
    scalarText(record.title) ||
    scalarText(record.name)
  )
}

function mapKeysToNodes(
  keys: string[],
  candidates: PaperGraphNodeItem[],
): Map<string, PaperGraphNodeItem> {
  const mapping = new Map<string, PaperGraphNodeItem>()
  const used = new Set<number>()
  for (const key of keys) {
    const direct =
      candidates.find((node) => !used.has(node.id) && String(node.id) === key) ??
      candidates.find((node) => !used.has(node.id) && node.title === key)
    if (direct) {
      mapping.set(key, direct)
      used.add(direct.id)
    }
  }
  let cursor = 0
  for (const key of keys) {
    if (mapping.has(key)) {
      continue
    }
    while (cursor < candidates.length && used.has(candidates[cursor].id)) {
      cursor += 1
    }
    if (cursor >= candidates.length) {
      break
    }
    const candidate = candidates[cursor]
    mapping.set(key, candidate)
    used.add(candidate.id)
    cursor += 1
  }
  return mapping
}

function buildModelStructure(model: PaperGraphNodeItem, index: GraphIndex): ModelStructure {
  const attributes = asRecord(model.attributes) ?? {}
  const modules = childrenOf(index, model.id).filter(
    (child) => child.knowledgeType.toUpperCase() === 'MODEL_MODULE',
  )
  const compositionRaw = asArray(
    attributes.composition ?? attributes.components ?? attributes.modules,
  )
  const workflowRaw = asArray(
    attributes.workflow ?? attributes.workflowSteps ?? attributes.steps,
  )
  const keySequence: string[] = []
  const register = (raw: unknown) => {
    const key = entryKey(raw)
    if (key && !keySequence.includes(key)) {
      keySequence.push(key)
    }
  }
  compositionRaw.forEach(register)
  workflowRaw.forEach(register)

  const moduleByKey = mapKeysToNodes(keySequence, modules)
  const moduleByTitle = new Map(modules.map((module) => [module.title, module]))

  const resolveEntryModule = (
    raw: unknown,
    allowIndexFallback: boolean,
    indexInList: number,
  ): PaperGraphNodeItem | null => {
    const key = entryKey(raw)
    if (key) {
      if (moduleByKey.has(key)) {
        return moduleByKey.get(key) ?? null
      }
      if (moduleByTitle.has(key)) {
        return moduleByTitle.get(key) ?? null
      }
    }
    if (allowIndexFallback && compositionRaw.length === modules.length) {
      return modules[indexInList] ?? null
    }
    return null
  }

  let composition: ModelCompositionItem[] = compositionRaw.map((raw, indexInList) => {
    const module = resolveEntryModule(raw, true, indexInList)
    const record = asRecord(raw)
    const key = entryKey(raw)
    const role = record
      ? scalarText(record.role) ||
        scalarText(record.description) ||
        scalarText(record.purpose) ||
        scalarText(record.note)
      : ''
    const rawTitle =
      (record ? scalarText(record.title) || scalarText(record.name) || scalarText(record.moduleTitle) : '') ||
      scalarText(raw)
    const title = module?.title ?? rawTitle ?? (key || '未命名模块')
    const resolvedRole =
      role ||
      (module ? firstText(asRecord(module.attributes) ?? {}, ['role', 'function', 'purpose', '作用']) : '')
    return { key, title: title || '未命名模块', role: resolvedRole, nodeId: module?.id ?? null }
  })
  if (composition.length === 0 && modules.length > 0) {
    composition = modules.map((module) => ({
      key: '',
      title: module.title,
      role:
        firstText(asRecord(module.attributes) ?? {}, ['role', 'function', 'purpose', '作用']) ||
        module.summary ||
        '',
      nodeId: module.id,
    }))
  }

  const workflow = workflowRaw
    .map((raw, indexInList) => {
      const record = asRecord(raw)
      const orderValue = Number(record?.order ?? record?.index ?? record?.seq)
      const order = Number.isFinite(orderValue) && orderValue > 0 ? orderValue : indexInList + 1
      const module = resolveEntryModule(raw, false, indexInList)
      const key = entryKey(raw)
      const step =
        (record && (scalarText(record.step) || scalarText(record.title) || scalarText(record.name))) ||
        scalarText(raw) ||
        `步骤 ${order}`
      const description = record
        ? scalarText(record.description) ||
          scalarText(record.detail) ||
          scalarText(record.content) ||
          scalarText(record.note)
        : ''
      const moduleTitle =
        module?.title ||
        (record &&
          (scalarText(record.moduleTitle) || scalarText(record.moduleName) || scalarText(record.module))) ||
        ''
      return {
        order,
        step,
        description,
        moduleTitle: moduleTitle || module?.title || '',
        moduleId: module?.id ?? null,
        fallbackKey: key,
      }
    })
    .sort((left, right) => left.order - right.order)
    .map((step) => ({
      order: step.order,
      step: step.step,
      description: step.description,
      moduleTitle:
        step.moduleTitle || (step.moduleId === null ? step.fallbackKey : ''),
      moduleId: step.moduleId,
    }))

  return {
    composition,
    workflow,
    modules: modules.map((module) =>
      toRef(
        module,
        firstText(asRecord(module.attributes) ?? {}, ['role', 'function', 'purpose', '作用']) ||
          undefined,
      ),
    ),
  }
}

function resolveModuleRefList(
  value: unknown,
  modelStructure: ModelStructure | null,
  index: GraphIndex,
): DetailNodeRef[] {
  const list = Array.isArray(value)
    ? value
    : typeof value === 'string'
      ? value.split(/[,，、;；]/)
      : value === null || value === undefined
        ? []
        : [value]
  const refs: DetailNodeRef[] = []
  for (const raw of list) {
    const key = entryKey(raw)
    if (!key) {
      continue
    }
    const byId = /^\d+$/.test(key) ? index.byId.get(Number(key)) : undefined
    if (byId) {
      refs.push(toRef(byId))
      continue
    }
    const matchedModule = modelStructure?.modules.find(
      (item) => item.title === key || item.nodeId !== null && String(item.nodeId) === key,
    )
    if (matchedModule) {
      refs.push(matchedModule)
      continue
    }
    const matchedWorkflow = modelStructure?.workflow.find(
      (step) => step.moduleId !== null && (step.moduleTitle === key || String(step.moduleId) === key),
    )
    if (matchedWorkflow && matchedWorkflow.moduleId !== null) {
      const node = index.byId.get(matchedWorkflow.moduleId)
      if (node) {
        refs.push(toRef(node))
        continue
      }
    }
    const record = asRecord(raw)
    if (record) {
      const note = scalarText(record.role) || scalarText(record.description)
      refs.push(syntheticRef(key, note || undefined))
    }
  }
  const deduped = new Map<string, DetailNodeRef>()
  for (const ref of refs) {
    const dedupeKey = ref.nodeId !== null ? `id:${ref.nodeId}` : `title:${ref.title}`
    if (!deduped.has(dedupeKey)) {
      deduped.set(dedupeKey, ref)
    }
  }
  return [...deduped.values()]
}

// ------------------------------------------------------------------ 实验记录与关联解析

interface ExperimentKeyMaps {
  datasets: Map<string, PaperGraphNodeItem>
  metrics: Map<string, PaperGraphNodeItem>
  methods: Map<string, PaperGraphNodeItem>
}

function experimentNodes(index: GraphIndex): PaperGraphNodeItem[] {
  return index.nodes
    .filter((node) => node.knowledgeType.toUpperCase() === 'EXPERIMENT')
    .sort((left, right) => left.id - right.id)
}

function buildExperimentKeyMaps(index: GraphIndex): ExperimentKeyMaps {
  const datasetCandidates = index.nodes
    .filter((node) => node.knowledgeType.toUpperCase() === 'DATASET')
    .sort((left, right) => left.id - right.id)
  const metricCandidates = index.nodes
    .filter((node) => node.knowledgeType.toUpperCase() === 'METRIC')
    .sort((left, right) => left.id - right.id)
  const methodCandidates = index.nodes
    .filter((node) => METHOD_FAMILY_TYPES.has(node.knowledgeType.toUpperCase()))
    .sort((left, right) => left.id - right.id)

  const datasetKeys: string[] = []
  const metricKeys: string[] = []
  const methodKeys: string[] = []
  const push = (list: string[], key: string) => {
    if (key && !list.includes(key)) {
      list.push(key)
    }
  }

  for (const experiment of experimentNodes(index)) {
    const attributes = asRecord(experiment.attributes) ?? {}
    asArray(attributes.datasetKeys).forEach((item) => push(datasetKeys, scalarText(item)))
    asArray(attributes.metricKeys).forEach((item) => push(metricKeys, scalarText(item)))
    asArray(attributes.methodKeys).forEach((item) => push(methodKeys, scalarText(item)))
    asArray(attributes.results).forEach((raw) => {
      const record = asRecord(raw)
      if (!record) {
        return
      }
      push(datasetKeys, scalarText(record.datasetKey) || scalarText(record.datasetId))
      push(metricKeys, scalarText(record.metricKey) || scalarText(record.metricId))
    })
  }

  return {
    datasets: mapKeysToNodes(datasetKeys, datasetCandidates),
    metrics: mapKeysToNodes(metricKeys, metricCandidates),
    methods: mapKeysToNodes(methodKeys, methodCandidates),
  }
}

function resultSummaryLine(row: ExperimentResultRow): string {
  const parts: string[] = []
  if (row.metricLabel) {
    parts.push(row.metricLabel)
  }
  if (row.datasetLabel) {
    parts.push(row.datasetLabel)
  }
  const context = parts.length > 0 ? `（${parts.join(' · ')}）` : ''
  const method = row.method || '方法未说明'
  const value = row.value || '数值未说明'
  const baseline = row.baseline ? `，对照 ${row.baseline}` : ''
  return `${method}${context}：${value}${baseline}`
}

function buildExperimentDetail(node: PaperGraphNodeItem, index: GraphIndex): ExperimentDetail {
  const attributes = asRecord(node.attributes) ?? {}
  const keyMaps = buildExperimentKeyMaps(index)
  const resolveKeyNode = (
    key: string,
    mapping: Map<string, PaperGraphNodeItem>,
  ): PaperGraphNodeItem | null => {
    if (!key) {
      return null
    }
    if (mapping.has(key)) {
      return mapping.get(key) ?? null
    }
    if (/^\d+$/.test(key)) {
      return index.byId.get(Number(key)) ?? null
    }
    return index.nodes.find((item) => item.title === key) ?? null
  }

  const datasetNodes = new Map<number, PaperGraphNodeItem>()
  const metricNodes = new Map<number, PaperGraphNodeItem>()
  const methodNodes = new Map<number, PaperGraphNodeItem>()

  asArray(attributes.datasetKeys).forEach((item) => {
    const matched = resolveKeyNode(scalarText(item), keyMaps.datasets)
    if (matched) {
      datasetNodes.set(matched.id, matched)
    }
  })
  asArray(attributes.metricKeys).forEach((item) => {
    const matched = resolveKeyNode(scalarText(item), keyMaps.metrics)
    if (matched) {
      metricNodes.set(matched.id, matched)
    }
  })
  asArray(attributes.methodKeys).forEach((item) => {
    const matched = resolveKeyNode(scalarText(item), keyMaps.methods)
    if (matched) {
      methodNodes.set(matched.id, matched)
    }
  })

  const results: ExperimentResultRow[] = asArray(attributes.results)
    .map((raw): ExperimentResultRow | null => {
      const record = asRecord(raw)
      if (!record) {
        return null
      }
      const datasetKey =
        scalarText(record.datasetKey) || scalarText(record.datasetId) || scalarText(record.dataset)
      const metricKey =
        scalarText(record.metricKey) || scalarText(record.metricId) || scalarText(record.metric)
      const methodKey = scalarText(record.methodKey)
      const datasetNode = resolveKeyNode(datasetKey, keyMaps.datasets)
      const metricNode = resolveKeyNode(metricKey, keyMaps.metrics)
      const methodNode = methodKey ? resolveKeyNode(methodKey, keyMaps.methods) : null
      if (datasetNode) {
        datasetNodes.set(datasetNode.id, datasetNode)
      }
      if (metricNode) {
        metricNodes.set(metricNode.id, metricNode)
      }
      const methodName =
        scalarText(record.method) ||
        scalarText(record.methodName) ||
        methodNode?.title ||
        ''
      if (!methodNode && methodName) {
        const matchedMethod = index.nodes.find((item) => item.title === methodName)
        if (matchedMethod && METHOD_FAMILY_TYPES.has(matchedMethod.knowledgeType.toUpperCase())) {
          methodNodes.set(matchedMethod.id, matchedMethod)
        }
      }
      const pageValue = Number(record.evidencePage ?? record.pageNumber)
      return {
        datasetLabel: datasetNode?.title ?? scalarText(record.datasetName) ?? '',
        datasetNodeId: datasetNode?.id ?? null,
        metricLabel: metricNode?.title ?? scalarText(record.metricName) ?? '',
        metricNodeId: metricNode?.id ?? null,
        method: methodName,
        value: scalarText(record.value ?? record.score ?? record.result),
        baseline: scalarText(record.baseline ?? record.baselineValue),
        comparison: scalarText(record.comparison ?? record.note),
        evidencePage: Number.isFinite(pageValue) && pageValue > 0 ? pageValue : null,
      }
    })
    .filter((row): row is ExperimentResultRow => row !== null)

  const findingNodes = childrenOf(index, node.id).filter(
    (child) => child.knowledgeType.toUpperCase() === 'FINDING',
  )
  const findingIds = new Set(findingNodes.map((child) => child.id))
  const endpointIds = new Set<number>([node.id, ...findingIds])

  const linkedMap = new Map<number, DetailNodeRef>()
  for (const relation of index.semanticRelations) {
    const sourceLinked = endpointIds.has(relation.sourceNodeId)
    const targetLinked = endpointIds.has(relation.targetNodeId)
    if (sourceLinked === targetLinked) {
      continue
    }
    const otherId = sourceLinked ? relation.targetNodeId : relation.sourceNodeId
    const other = index.byId.get(otherId)
    if (!other || other.knowledgeType.toUpperCase() !== 'CONCLUSION') {
      continue
    }
    const note = relationLabel(relation)
    if (!linkedMap.has(other.id)) {
      linkedMap.set(other.id, toRef(other, note))
    }
  }
  const linkedConclusions = [...linkedMap.values()]
  const linkedIds = new Set(linkedMap.keys())
  const boardConclusions = index.nodes
    .filter(
      (item) =>
        item.knowledgeType.toUpperCase() === 'CONCLUSION' &&
        item.board === node.board &&
        !linkedIds.has(item.id),
    )
    .map((item) => toRef(item))

  return {
    experimentType: firstText(attributes, ['experimentType', '实验类型']),
    purpose: firstText(attributes, ['purpose', 'objective', '实验目的']),
    setup: firstText(attributes, ['setup', 'settings', 'environment', '实验设置']),
    results,
    datasets: [...datasetNodes.values()].map((item) => toRef(item)),
    metrics: [...metricNodes.values()].map((item) => toRef(item)),
    methods: [...methodNodes.values()].map((item) => toRef(item)),
    findingsText: firstText(attributes, ['findings', 'experimentFindings', '实验发现']),
    findingNodes: findingNodes.map((item) => toRef(item)),
    linkedConclusions,
    boardConclusions,
  }
}

function mergeVerification(
  map: Map<number, ExperimentVerification>,
  experiment: PaperGraphNodeItem,
  index: GraphIndex,
  payload: {
    label?: string
    description?: string
    evidenceText?: string
    direct: boolean
    inheritedFrom?: string
  },
): void {
  let item = map.get(experiment.id)
  if (!item) {
    const detail = buildExperimentDetail(experiment, index)
    item = {
      experimentId: experiment.id,
      experimentTitle: experiment.title,
      labels: [],
      descriptions: [],
      evidenceTexts: [],
      direct: false,
      inheritedFrom: '',
      experimentType: detail.experimentType,
      purpose: detail.purpose,
      findingSummary: detail.findingsText,
      resultSummaries: detail.results.map(resultSummaryLine),
    }
    map.set(experiment.id, item)
  }
  if (payload.label && !item.labels.includes(payload.label)) {
    item.labels.push(payload.label)
  }
  if (payload.description && !item.descriptions.includes(payload.description)) {
    item.descriptions.push(payload.description)
  }
  if (payload.evidenceText && !item.evidenceTexts.includes(payload.evidenceText)) {
    item.evidenceTexts.push(payload.evidenceText)
  }
  if (payload.direct) {
    item.direct = true
    item.inheritedFrom = ''
  } else if (!item.direct && payload.inheritedFrom && !item.inheritedFrom) {
    item.inheritedFrom = payload.inheritedFrom
  }
}

function buildExperimentVerifications(
  node: PaperGraphNodeItem,
  index: GraphIndex,
): ExperimentVerification[] {
  const type = node.knowledgeType.toUpperCase()
  if (type !== 'MODEL' && type !== 'MODEL_MODULE') {
    return []
  }
  const candidates: Array<{ node: PaperGraphNodeItem; inheritedFrom: string }> = [
    { node, inheritedFrom: '' },
  ]
  if (type === 'MODEL_MODULE' && node.parentId !== null && node.parentId !== undefined) {
    const parent = index.byId.get(node.parentId)
    if (parent && parent.knowledgeType.toUpperCase() === 'MODEL') {
      candidates.push({ node: parent, inheritedFrom: parent.title })
    }
  }
  const candidateIds = new Set(candidates.map((item) => item.node.id))
  const map = new Map<number, ExperimentVerification>()

  for (const relation of index.semanticRelations) {
    if (!candidateIds.has(relation.sourceNodeId) && !candidateIds.has(relation.targetNodeId)) {
      continue
    }
    for (const candidate of candidates) {
      const isSource = relation.sourceNodeId === candidate.node.id
      const isTarget = relation.targetNodeId === candidate.node.id
      if (!isSource && !isTarget) {
        continue
      }
      const otherId = isSource ? relation.targetNodeId : relation.sourceNodeId
      const other = index.byId.get(otherId)
      if (!other) {
        continue
      }
      let experiment: PaperGraphNodeItem | null = null
      if (other.knowledgeType.toUpperCase() === 'EXPERIMENT') {
        experiment = other
      } else if (other.knowledgeType.toUpperCase() === 'FINDING' && other.parentId !== null && other.parentId !== undefined) {
        const parent = index.byId.get(other.parentId)
        if (parent && parent.knowledgeType.toUpperCase() === 'EXPERIMENT') {
          experiment = parent
        }
      }
      if (!experiment) {
        continue
      }
      const evidenceTexts = evidenceForRelation(index, relation.id)
      mergeVerification(map, experiment, index, {
        label: relationLabel(relation),
        description: relation.description?.trim() ?? '',
        evidenceText: evidenceTexts.join(' '),
        direct: !candidate.inheritedFrom,
        inheritedFrom: candidate.inheritedFrom || undefined,
      })
    }
  }

  for (const experiment of experimentNodes(index)) {
    const detail = buildExperimentDetail(experiment, index)
    const methodIds = new Set(
      detail.methods
        .map((item) => item.nodeId)
        .filter((id): id is number => id !== null),
    )
    for (const candidate of candidates) {
      if (!methodIds.has(candidate.node.id)) {
        continue
      }
      const existing = map.get(experiment.id)
      if (existing) {
        if (!candidate.inheritedFrom) {
          existing.direct = true
          existing.inheritedFrom = ''
        }
        continue
      }
      mergeVerification(map, experiment, index, {
        label: '实验应用',
        description: `实验记录的关联方法 / 模型中包含「${candidate.node.title}」。`,
        direct: !candidate.inheritedFrom,
        inheritedFrom: candidate.inheritedFrom || undefined,
      })
    }
  }

  return [...map.values()].sort((left, right) => {
    if (left.direct !== right.direct) {
      return left.direct ? -1 : 1
    }
    return left.experimentId - right.experimentId
  })
}

// ------------------------------------------------------------------ 各知识类型详情

function buildModelDetail(node: PaperGraphNodeItem, index: GraphIndex): ModelDetail {
  const attributes = asRecord(node.attributes) ?? {}
  const structure = buildModelStructure(node, index)
  return {
    inputs: firstText(attributes, ['inputs', 'input', '输入']),
    outputs: firstText(attributes, ['outputs', 'output', '输出']),
    modules: structure.modules,
    composition: structure.composition,
    workflow: structure.workflow,
    verifications: buildExperimentVerifications(node, index),
  }
}

function buildModuleDetail(node: PaperGraphNodeItem, index: GraphIndex): ModuleDetail {
  const attributes = asRecord(node.attributes) ?? {}
  const parent =
    node.parentId !== null && node.parentId !== undefined ? index.byId.get(node.parentId) : undefined
  const parentModel = parent && parent.knowledgeType.toUpperCase() === 'MODEL' ? parent : null
  const structure = parentModel ? buildModelStructure(parentModel, index) : null

  const upstream = resolveModuleRefList(
    attributes.upstream ?? attributes.upstreamKeys ?? attributes.upstreamModules,
    structure,
    index,
  )
  const downstream = resolveModuleRefList(
    attributes.downstream ?? attributes.downstreamKeys ?? attributes.downstreamModules,
    structure,
    index,
  )

  if (structure) {
    const workflowIndex = structure.workflow.findIndex((step) => step.moduleId === node.id)
    if (workflowIndex >= 0) {
      const addNeighbor = (target: DetailNodeRef[], step: ModelWorkflowStep | undefined) => {
        if (!step || step.moduleId === null || step.moduleId === node.id) {
          return
        }
        const neighbor = index.byId.get(step.moduleId)
        if (neighbor && !target.some((item) => item.nodeId === neighbor.id)) {
          target.push(toRef(neighbor, '来自所属模型工作流程'))
        }
      }
      addNeighbor(upstream, structure.workflow[workflowIndex - 1])
      addNeighbor(downstream, structure.workflow[workflowIndex + 1])
    }
  }

  return {
    parentModel: parentModel ? toRef(parentModel) : null,
    role: firstText(attributes, ['role', 'function', 'purpose', '作用']),
    inputs: firstText(attributes, ['inputs', 'input', '输入']),
    outputs: firstText(attributes, ['outputs', 'output', '输出']),
    description: node.content?.trim() ?? '',
    upstream,
    downstream,
    experimentRole: firstText(attributes, [
      'experimentRole',
      'experimentRoles',
      'experimentUsage',
      '在实验中的作用',
    ]),
    verifications: buildExperimentVerifications(node, index),
  }
}

function buildAlgorithmDetail(node: PaperGraphNodeItem, index: GraphIndex): AlgorithmDetail {
  const attributes = asRecord(node.attributes) ?? {}
  const children = childrenOf(index, node.id)
  return {
    steps: entriesFromValue(attributes.steps ?? attributes.algorithmSteps, true),
    stepNodes: children
      .filter((child) => child.knowledgeType.toUpperCase() === 'ALGORITHM_STEP')
      .map((child) => toRef(child)),
    mechanisms: entriesFromValue(attributes.mechanisms ?? attributes.keyMechanisms, true),
    mechanismNodes: children
      .filter((child) => child.knowledgeType.toUpperCase() === 'MECHANISM')
      .map((child) => toRef(child)),
    formula: firstText(attributes, ['formula', 'formulas', '公式']),
    pseudocode: firstText(attributes, ['pseudocode', 'pseudoCode', '伪代码']),
    complexity: firstText(attributes, ['complexity', '复杂度']),
  }
}

function buildTheoryDetail(node: PaperGraphNodeItem, index: GraphIndex): TheoryDetail {
  const attributes = asRecord(node.attributes) ?? {}
  const children = childrenOf(index, node.id)
  return {
    concepts: entriesFromValue(attributes.concepts ?? attributes.coreConcepts ?? attributes.核心概念, true),
    conceptNodes: children
      .filter((child) => child.knowledgeType.toUpperCase() === 'CONCEPT')
      .map((child) => toRef(child)),
    derivation: entriesFromValue(attributes.derivation ?? attributes.derivations ?? attributes.推导依据),
    applications: entriesFromValue(
      attributes.application ?? attributes.applications ?? attributes.theoryApplication ?? attributes.应用,
    ),
    applicationNodes: children
      .filter((child) => child.knowledgeType.toUpperCase() === 'THEORY_APPLICATION')
      .map((child) => toRef(child)),
  }
}

function buildDataProcessingDetail(
  node: PaperGraphNodeItem,
  index: GraphIndex,
): DataProcessingDetail {
  const attributes = asRecord(node.attributes) ?? {}
  const children = childrenOf(index, node.id)
  return {
    pipeline: entriesFromValue(attributes.pipeline ?? attributes.process ?? attributes.steps, true),
    operationNodes: children
      .filter((child) => child.knowledgeType.toUpperCase() === 'DATA_OPERATION')
      .map((child) => toRef(child)),
    parameters: entriesFromValue(attributes.parameters ?? attributes.params ?? attributes.参数),
    dataChanges: entriesFromValue(
      attributes.dataChanges ?? attributes.dataChange ?? attributes.数据变化,
    ),
  }
}

function buildExperimentContext(node: PaperGraphNodeItem, index: GraphIndex): ExperimentContext | null {
  if (node.knowledgeType.toUpperCase() !== 'FINDING') {
    return null
  }
  if (node.parentId === null || node.parentId === undefined) {
    return null
  }
  const parent = index.byId.get(node.parentId)
  if (!parent || parent.knowledgeType.toUpperCase() !== 'EXPERIMENT') {
    return null
  }
  return { experimentId: parent.id, experimentTitle: parent.title }
}

function detailKindFor(type: string): PaperGraphDetailKind {
  switch (type) {
    case 'MODEL':
      return 'model'
    case 'MODEL_MODULE':
      return 'module'
    case 'ALGORITHM':
      return 'algorithm'
    case 'THEORY':
      return 'theory'
    case 'DATA_PROCESSING':
      return 'data'
    case 'EXPERIMENT':
      return 'experiment'
    case 'FINDING':
      return 'finding'
    case 'CONCLUSION':
      return 'conclusion'
    default:
      return 'generic'
  }
}

export function buildPaperGraphNodeDetail(
  node: PaperGraphNodeItem,
  graph: PaperGraphDetail | null,
): PaperGraphNodeDetail {
  const index = buildGraphIndex(graph)
  const type = (node.knowledgeType ?? '').toUpperCase()
  const kind = detailKindFor(type)
  const layer = paperGraphExperimentLayer(type)
  const childGroups = buildChildGroups(childrenOf(index, node.id))
  const attributesRecord = asRecord(node.attributes) ?? {}
  let attributes: DetailAttributeItem[] = []
  let model: ModelDetail | undefined
  let moduleDetail: ModuleDetail | undefined
  let algorithm: AlgorithmDetail | undefined
  let theory: TheoryDetail | undefined
  let data: DataProcessingDetail | undefined
  let experiment: ExperimentDetail | undefined
  const experimentContext = buildExperimentContext(node, index)
  let verifications: ExperimentVerification[] = []

  if (kind === 'model') {
    model = buildModelDetail(node, index)
    verifications = model.verifications
    attributes = buildExtraAttributes(attributesRecord, [
      'inputs',
      'input',
      '输入',
      'outputs',
      'output',
      '输出',
      'composition',
      'components',
      'modules',
      'workflow',
      'workflowSteps',
      'steps',
    ])
  } else if (kind === 'module') {
    moduleDetail = buildModuleDetail(node, index)
    verifications = moduleDetail.verifications
    attributes = buildExtraAttributes(attributesRecord, [
      'role',
      'function',
      'purpose',
      '作用',
      'inputs',
      'input',
      '输入',
      'outputs',
      'output',
      '输出',
      'upstream',
      'downstream',
      'upstreamKeys',
      'downstreamKeys',
      'upstreamModules',
      'downstreamModules',
      'experimentRole',
      'experimentRoles',
      'experimentUsage',
      '在实验中的作用',
    ])
  } else if (kind === 'algorithm') {
    algorithm = buildAlgorithmDetail(node, index)
    attributes = buildExtraAttributes(attributesRecord, [
      'steps',
      'algorithmSteps',
      'mechanisms',
      'keyMechanisms',
      'formula',
      'formulas',
      '公式',
      'pseudocode',
      'pseudoCode',
      '伪代码',
      'complexity',
      '复杂度',
    ])
  } else if (kind === 'theory') {
    theory = buildTheoryDetail(node, index)
    attributes = buildExtraAttributes(attributesRecord, [
      'concepts',
      'coreConcepts',
      '核心概念',
      'derivation',
      'derivations',
      '推导依据',
      'application',
      'applications',
      'theoryApplication',
      '应用',
    ])
  } else if (kind === 'data') {
    data = buildDataProcessingDetail(node, index)
    attributes = buildExtraAttributes(attributesRecord, [
      'pipeline',
      'process',
      'steps',
      'parameters',
      'params',
      '参数',
      'dataChanges',
      'dataChange',
      '数据变化',
    ])
  } else if (kind === 'experiment') {
    experiment = buildExperimentDetail(node, index)
    attributes = buildExtraAttributes(attributesRecord, [
      'experimentType',
      '实验类型',
      'purpose',
      'objective',
      '实验目的',
      'setup',
      'settings',
      'environment',
      '实验设置',
      'datasetKeys',
      'metricKeys',
      'methodKeys',
      'results',
      'findings',
      'experimentFindings',
      '实验发现',
    ])
  } else {
    attributes = buildExtraAttributes(attributesRecord, [])
  }

  return {
    kind,
    typeLabel: paperGraphKnowledgeTypeLabel(type),
    layer,
    childGroups,
    attributes,
    model,
    module: moduleDetail,
    algorithm,
    theory,
    data,
    experiment,
    experimentContext,
    verifications,
  }
}
