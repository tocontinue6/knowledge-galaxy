<script setup lang="ts">
import { computed } from 'vue'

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
  researchBackground: '研究背景',
  researchMethods: '研究方法',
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
}

const props = defineProps<{ content: Record<string, unknown> | null }>()

const entries = computed(() => Object.entries(props.content ?? {}))

function label(key: string): string {
  return FIELD_LABELS[key] ?? key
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
</script>

<template>
  <div class="report-content">
    <template v-for="[key, value] in entries" :key="key">
      <h4 class="field-title">{{ label(key) }}</h4>
      <ReportContentView v-if="isObject(value)" :content="value" class="nested" />
      <ul v-else-if="Array.isArray(value) && value.length === 0" class="field-list">
        <li class="muted">（无数据）</li>
      </ul>
      <ul v-else-if="Array.isArray(value) && isScalarArray(value)" class="field-list">
        <li v-for="(item, index) in value" :key="index">{{ scalar(item) }}</li>
      </ul>
      <div v-else-if="Array.isArray(value)" class="object-list">
        <div v-for="(item, index) in value" :key="index" class="object-item">
          <span class="item-index">#{{ index + 1 }}</span>
          <ReportContentView v-if="isObject(item)" :content="item" class="nested" />
          <p v-else class="field-text">{{ compact(item) }}</p>
        </div>
      </div>
      <p v-else class="field-text">{{ scalar(value) }}</p>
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
