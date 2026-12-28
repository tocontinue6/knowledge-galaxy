<script setup lang="ts">
import { computed, ref } from 'vue'

/** 字段中文标签：与后端 ReportContentRenderer 保持一致 */
const FIELD_LABELS: Record<string, string> = {
  researchProblem: '研究问题',
  method: '研究方法',
  dataAndMaterials: '数据与材料',
  experiments: '实验设计',
  results: '实验结果',
  innovations: '创新点',
  limitations: '局限性',
  conclusions: '结论',
  keywords: '关键词',
  sources: '来源证据',
  dimensions: '比较维度',
  dimension: '维度',
  items: '条目',
  value: '取值',
  paperId: '文献 ID',
  pageNumber: '页码',
  evidenceText: '证据原文',
  summary: '综述',
  rawText: '原始输出',
  notice: '说明',
  goal: '学习目标',
  steps: '学习步骤',
  knowledgeId: '知识节点 ID',
  reason: '推荐理由',
  action: '建议动作',
  suggestion: '延伸建议',
  title: '标题',
  description: '描述',
  confidence: '置信度',
  paperTitle: '论文标题',
  content: '详细内容',
  graphInfo: '图谱信息',
  graphScope: '图谱来源',
  graphRevision: '图谱修订号',
  graphUpdatedAt: '图谱更新时间',
  nodeCount: '节点数',
  relationCount: '关系数',
  evidenceCount: '证据数',
  annotationCount: '批注数',
  graphNotice: '图谱说明',
  researchBackground: '研究背景（研究问题）',
  researchMethods: '研究方法',
  experimentalDesign: '实验设计',
  paperConclusions: '论文结论',
  overview: '概述',
  points: '要点',
  text: '正文',
  details: '补充信息',
  extraAnnotations: '其他阅读批注',
  experimentalResults: '实验结果',
  limitationsAndFuture: '不足与局限',
  boardTitle: '板块名称',
  boardSummary: '板块概述',
  knowledgeType: '知识类型',
  claimNature: '陈述性质',
  methodNature: '方法性质',
  experimentData: '实验数据',
  evidenceItems: '原文证据',
  needsConfirmation: '待确认',
  children: '子节点',
  section: '章节',
  evidenceNature: '证据性质',
  reasoning: '推理依据',
  evidenceLevel: '证据程度',
  semanticRelations: '重要语义关联',
  sourceNode: '起点',
  targetNode: '终点',
  relationType: '关系类型',
  relationDescription: '关系说明',
  annotations: '阅读批注',
  quote: '原文摘录',
  comment: '批注内容',
  color: '批注颜色',
  analysisBasis: '分析依据',
  participatingPapers: '参与比较论文',
  publicationYear: '发表年份',
  commonMethods: '共同研究方法对比',
  researchRelations: '跨论文研究关系与方法演进',
  knowledgeName: '共同知识',
  papers: '涉及论文',
  nodeTitle: '图谱节点',
  usage: '在本文中的作用',
  differences: '差异',
  improvements: '改进点',
  comparison: '对比结论',
  dataProcessingComparison: '数据处理对比',
  experimentComparison: '实验技术对比',
  aspect: '对比方面',
  approach: '具体做法',
  paperProsCons: '各论文优缺点与局限',
  advantages: '优点',
  disadvantages: '缺点',
  authorLimitations: '作者明确指出的局限',
  aiLimitations: 'AI 分析的潜在局限',
  overallSummary: '综合对比结论',
}

type FieldPath = Array<string | number>

const props = withDefaults(
  defineProps<{
    content: Record<string, unknown> | null
    /** 编辑模式：直接在原正文位置渲染可编辑控件 */
    editable?: boolean
    /** 当前层级在报告 JSON 中的路径，用于回传字段修改 */
    path?: FieldPath
  }>(),
  {
    editable: false,
    path: () => [],
  },
)

const emit = defineEmits<{
  updateField: [path: FieldPath, value: unknown]
}>()

/** 证据类字段默认折叠，避免报告正文被大段证据原文占满，用户需要时再展开查看 */
const COLLAPSIBLE_KEYS = new Set(['sources', 'evidenceItems'])

const entries = computed(() => Object.entries(props.content ?? {}))
const expandedKeys = ref<Record<string, boolean>>({})

function label(key: string): string {
  return FIELD_LABELS[key] ?? key
}

function isCollapsible(key: string): boolean {
  return COLLAPSIBLE_KEYS.has(key)
}

function isCollapsed(key: string): boolean {
  return isCollapsible(key) && !expandedKeys.value[key]
}

function toggleKey(key: string): void {
  if (!isCollapsible(key)) {
    return
  }
  expandedKeys.value = {
    ...expandedKeys.value,
    [key]: !expandedKeys.value[key],
  }
}

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function isScalarArray(value: unknown): boolean {
  return (
    Array.isArray(value) &&
    value.every((item) => item === null || ['string', 'number', 'boolean'].includes(typeof item))
  )
}

function scalar(value: unknown): string {
  if (value === null || value === undefined || value === '') {
    return '（空）'
  }
  return String(value)
}

function compact(value: unknown): string {
  if (typeof value === 'object' && value !== null) {
    return JSON.stringify(value)
  }
  return scalar(value)
}

/** 按文本长度估算默认行数，配合 CSS field-sizing 让原文编辑区随内容自然伸展 */
function rowsFor(value: unknown): number {
  const text = value === null || value === undefined ? '' : String(value)
  const lines = text.split('\n').length
  return Math.min(12, Math.max(1, lines + Math.floor(text.length / 90)))
}

/** 保留原始标量类型，避免数字字段编辑后被写成字符串 */
function coerceScalar(raw: string, original: unknown): unknown {
  if (typeof original === 'number') {
    const trimmed = raw.trim()
    if (trimmed === '') {
      return null
    }
    const parsed = Number(trimmed)
    return Number.isFinite(parsed) ? parsed : raw
  }
  return raw
}

function onScalarInput(key: string, raw: string, original: unknown): void {
  emit('updateField', [...props.path, key], coerceScalar(raw, original))
}

function onBooleanChange(key: string, raw: string): void {
  emit('updateField', [...props.path, key], raw === 'true')
}

function onArrayItemInput(key: string, index: number, raw: string, original: unknown): void {
  emit('updateField', [...props.path, key, index], coerceScalar(raw, original))
}

function forwardUpdate(path: FieldPath, value: unknown): void {
  emit('updateField', path, value)
}
</script>

<template>
  <div class="report-content" :class="{ 'is-editable': editable }">
    <template v-for="[key, value] in entries" :key="key">
      <button
        v-if="isCollapsible(key)"
        type="button"
        class="field-title collapsible-title"
        :aria-expanded="!isCollapsed(key)"
        :aria-label="`${isCollapsed(key) ? '展开' : '收起'}${label(key)}`"
        @click="toggleKey(key)"
      >
        <span
          class="collapse-triangle"
          :class="{ 'is-expanded': !isCollapsed(key) }"
          aria-hidden="true"
        >▸</span>
        <span>{{ label(key) }}</span>
        <span class="collapse-hint">{{ isCollapsed(key) ? '点击展开' : '点击收起' }}</span>
      </button>
      <h4 v-else class="field-title">{{ label(key) }}</h4>
      <div v-show="!isCollapsed(key)" :class="{ 'collapsible-body': isCollapsible(key) }">
        <ReportContentView
          v-if="isObject(value)"
          :content="value"
          :editable="editable"
          :path="[...path, key]"
          class="nested"
          @update-field="forwardUpdate"
        />
        <ul
          v-else-if="Array.isArray(value) && value.length === 0"
          class="field-list"
          :class="{ 'is-editable': editable }"
        >
          <li class="muted">（无数据）</li>
        </ul>
        <ul
          v-else-if="Array.isArray(value) && isScalarArray(value)"
          class="field-list"
          :class="{ 'is-editable': editable }"
        >
          <li v-for="(item, index) in value" :key="index" class="scalar-item">
            <textarea
              v-if="editable && (typeof item === 'string' || item === null || item === undefined)"
              class="inline-editor"
              :rows="rowsFor(item)"
              :value="item === null || item === undefined ? '' : String(item)"
              placeholder="（空）"
              @input="
                onArrayItemInput(
                  key,
                  index,
                  ($event.target as HTMLTextAreaElement).value,
                  item,
                )
              "
            ></textarea>
            <input
              v-else-if="editable && typeof item === 'number'"
              type="number"
              class="inline-editor is-single"
              :value="item"
              @input="
                onArrayItemInput(
                  key,
                  index,
                  ($event.target as HTMLInputElement).value,
                  item,
                )
              "
            />
            <select
              v-else-if="editable && typeof item === 'boolean'"
              class="inline-editor is-single"
              :value="String(item)"
              @change="
                emit('updateField', [...path, key, index], ($event.target as HTMLSelectElement).value === 'true')
              "
            >
              <option value="true">是</option>
              <option value="false">否</option>
            </select>
            <template v-else>{{ scalar(item) }}</template>
          </li>
        </ul>
        <div v-else-if="Array.isArray(value)" class="object-list">
          <div v-for="(item, index) in value" :key="index" class="object-item">
            <span class="item-index">#{{ index + 1 }}</span>
            <ReportContentView
              v-if="isObject(item)"
              :content="item"
              :editable="editable"
              :path="[...path, key, index]"
              class="nested"
              @update-field="forwardUpdate"
            />
            <p v-else class="field-text">{{ compact(item) }}</p>
          </div>
        </div>
        <template v-else-if="editable">
          <textarea
            v-if="typeof value === 'string' || value === null || value === undefined"
            class="inline-editor"
            :rows="rowsFor(value)"
            :value="value === null || value === undefined ? '' : String(value)"
            placeholder="（空）"
            @input="
              onScalarInput(key, ($event.target as HTMLTextAreaElement).value, value)
            "
          ></textarea>
          <input
            v-else-if="typeof value === 'number'"
            type="number"
            class="inline-editor is-single"
            :value="value"
            @input="onScalarInput(key, ($event.target as HTMLInputElement).value, value)"
          />
          <select
            v-else-if="typeof value === 'boolean'"
            class="inline-editor is-single"
            :value="String(value)"
            @change="onBooleanChange(key, ($event.target as HTMLSelectElement).value)"
          >
            <option value="true">是</option>
            <option value="false">否</option>
          </select>
          <p v-else class="field-text">{{ scalar(value) }}</p>
        </template>
        <p v-else class="field-text">{{ scalar(value) }}</p>
      </div>
    </template>
  </div>
</template>

<style scoped>
.report-content {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.field-title {
  margin: var(--space-3) 0 var(--space-1);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.collapsible-title {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  align-self: flex-start;
  padding: 0;
  font-family: inherit;
  cursor: pointer;
  background: none;
  border: none;
}

.collapsible-title:hover {
  color: var(--color-primary);
}

.collapse-triangle {
  display: inline-block;
  font-size: 10px;
  color: var(--color-text-tertiary);
  transition: transform 0.15s ease;
}

.collapse-triangle.is-expanded {
  transform: rotate(90deg);
}

.collapse-hint {
  font-size: var(--font-size-2xs);
  font-weight: var(--font-weight-normal);
  color: var(--color-text-tertiary);
}

.collapsible-body {
  padding-left: var(--space-3);
}

.field-text {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: 1.7;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
}

.field-list {
  margin: 0;
  padding-left: var(--space-4);
  font-size: var(--font-size-sm);
  line-height: 1.7;
  color: var(--color-text-secondary);
}

.field-list.is-editable {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-left: 0;
  list-style: none;
}

.scalar-item {
  min-width: 0;
}

.inline-editor {
  display: block;
  box-sizing: border-box;
  width: 100%;
  min-height: 32px;
  padding: 6px 9px;
  font-family: inherit;
  font-size: var(--font-size-sm);
  line-height: 1.7;
  color: var(--color-text-primary);
  background-color: #fff;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md, 8px);
  outline: none;
  resize: vertical;
  transition:
    border-color 0.15s ease,
    box-shadow 0.15s ease,
    background-color 0.15s ease;
  field-sizing: content;
}

.inline-editor.is-single {
  min-height: 32px;
  resize: none;
}

.inline-editor:hover {
  border-color: var(--color-primary-light-5);
}

.inline-editor:focus {
  background-color: var(--color-bg-surface);
  border-color: var(--color-primary);
  box-shadow: 0 0 0 2px rgba(113, 142, 175, 0.16);
}

.inline-editor::placeholder {
  color: var(--color-text-tertiary);
}

.muted {
  color: var(--color-text-tertiary);
  list-style: none;
  margin-left: calc(-1 * var(--space-4));
}

.object-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.object-item {
  border-left: 2px solid var(--color-border);
  padding-left: var(--space-3);
}

.item-index {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.nested {
  padding-left: var(--space-3);
  border-left: 1px solid var(--color-border);
}
</style>
