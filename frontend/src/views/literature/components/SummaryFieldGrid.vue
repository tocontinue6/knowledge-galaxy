<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import type { StructuredSummaryContent } from '@/types/analysis'
import { UNCERTAIN_MARKER, isUncertainValue } from '@/utils/analysis'

type TextFieldKey =
  | 'researchProblem'
  | 'method'
  | 'dataAndMaterials'
  | 'experiments'
  | 'results'
  | 'conclusions'
type ListFieldKey = 'innovations' | 'limitations' | 'keywords'

interface TextFieldDef {
  key: TextFieldKey
  label: string
  kind: 'text'
}

interface ListFieldDef {
  key: ListFieldKey
  label: string
  kind: 'list'
}

type SummaryFieldDef = TextFieldDef | ListFieldDef

/** 九张字段卡的展示顺序与文案，与后端 Prompt 约定一一对应 */
const SUMMARY_FIELDS: SummaryFieldDef[] = [
  { key: 'researchProblem', label: '研究问题', kind: 'text' },
  { key: 'method', label: '方法', kind: 'text' },
  { key: 'dataAndMaterials', label: '数据与材料', kind: 'text' },
  { key: 'experiments', label: '实验', kind: 'text' },
  { key: 'results', label: '结果', kind: 'text' },
  { key: 'innovations', label: '创新点', kind: 'list' },
  { key: 'limitations', label: '局限', kind: 'list' },
  { key: 'conclusions', label: '结论', kind: 'text' },
  { key: 'keywords', label: '关键词', kind: 'list' },
]

/** 字段名到中文标签的映射，供证据列表复用，避免两处各写一份 */
const FIELD_LABELS: Record<string, string> = Object.fromEntries(
  SUMMARY_FIELDS.map((field) => [field.key, field.label]),
)

interface FieldView {
  key: string
  label: string
  /** 文本字段的内容，列表字段为 null */
  text: string | null
  /** 列表字段的标签，文本字段为 null */
  tags: string[] | null
  /** 整个字段均无法确认时用灰色 + 警示图标区分 */
  uncertain: boolean
}

interface Props {
  paperId: number
  content: StructuredSummaryContent
}

const props = defineProps<Props>()

const router = useRouter()

/** 空字符串与空数组按「暂无内容」处理，不冒充结论 */
function normalizeText(value: string | null | undefined): string | null {
  const text = (value ?? '').trim()
  return text ? text : null
}

function normalizeList(value: string[] | null | undefined): string[] {
  if (!Array.isArray(value)) {
    return []
  }
  return value.map((item) => item.trim()).filter(Boolean)
}

const fieldViews = computed<FieldView[]>(() =>
  SUMMARY_FIELDS.map((field) => {
    if (field.kind === 'text') {
      const text = normalizeText(props.content[field.key])
      return {
        key: field.key,
        label: field.label,
        text,
        tags: null,
        uncertain: isUncertainValue(text),
      }
    }
    const tags = normalizeList(props.content[field.key])
    return {
      key: field.key,
      label: field.label,
      text: null,
      tags,
      uncertain: tags.length > 0 && tags.every(isUncertainValue),
    }
  }),
)

const sources = computed(() => props.content.sources ?? [])

function fieldLabel(field: string): string {
  return FIELD_LABELS[field] ?? (field || '未标注字段')
}

/** 证据页码为 PDF 物理页序号，点击进入阅读器并定位到该页 */
function openSource(pageNumber: number): void {
  void router.push({
    name: 'literature-read',
    params: { paperId: props.paperId },
    query: { page: String(pageNumber) },
  })
}
</script>

<template>
  <div class="summary-view">
    <div class="field-grid">
      <article
        v-for="field in fieldViews"
        :key="field.key"
        class="field-card"
        :class="{ 'is-uncertain': field.uncertain }"
      >
        <header class="field-head">
          <span class="field-label">{{ field.label }}</span>
          <svg
            v-if="field.uncertain"
            class="uncertain-icon"
            viewBox="0 0 16 16"
            role="img"
            :aria-label="UNCERTAIN_MARKER"
          >
            <path
              d="M8 1.8 14.6 13.6H1.4L8 1.8Z"
              fill="none"
              stroke="currentColor"
              stroke-width="1.2"
              stroke-linejoin="round"
            />
            <path d="M8 6.1v3.5" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" />
            <circle cx="8" cy="11.6" r="0.8" fill="currentColor" />
          </svg>
        </header>

        <p v-if="field.text !== null" class="field-text">{{ field.text }}</p>
        <div v-else-if="(field.tags ?? []).length > 0" class="field-tags">
          <el-tag
            v-for="tag in field.tags ?? []"
            :key="tag"
            size="small"
            effect="light"
            class="field-tag"
            :class="{ 'is-uncertain': isUncertainValue(tag) }"
          >
            {{ tag }}
          </el-tag>
        </div>
        <p v-else class="field-empty">暂无内容</p>
      </article>
    </div>

    <section class="source-block">
      <h4 class="source-title">证据来源</h4>
      <p v-if="sources.length === 0" class="source-empty">该摘要未附带证据片段</p>
      <ul v-else class="source-list">
        <li
          v-for="(source, index) in sources"
          :key="`${source.field}-${source.pageNumber}-${index}`"
          class="source-item"
        >
          <div class="source-meta">
            <span class="source-field">{{ fieldLabel(source.field) }}</span>
            <el-button link type="primary" size="small" @click="openSource(source.pageNumber)">
              第 {{ source.pageNumber }} 页
            </el-button>
          </div>
          <p class="source-text">{{ source.evidenceText }}</p>
        </li>
      </ul>
    </section>
  </div>
</template>

<style scoped>
.summary-view {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.field-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: var(--space-3);
}

.field-card {
  padding: var(--space-3) var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

/* 无法确认的字段整体降级为灰色，避免被当成确定结论 */
.field-card.is-uncertain {
  background-color: var(--color-bg-subtle);
  border-color: var(--color-border-strong);
}

.field-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
}

.field-label {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
}

.is-uncertain .field-label {
  color: var(--color-text-tertiary);
}

.uncertain-icon {
  flex: none;
  width: 14px;
  height: 14px;
  color: var(--color-warning);
}

.field-text {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
  white-space: pre-wrap;
}

.is-uncertain .field-text {
  color: var(--color-text-tertiary);
}

.field-tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.field-tag.is-uncertain {
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-subtle);
  border-color: var(--color-border-strong);
}

.field-empty {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.source-block {
  padding-top: var(--space-2);
  border-top: 1px solid var(--color-border);
}

.source-title {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.source-empty {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.source-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.source-item {
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-sm);
}

.source-meta {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.source-field {
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.source-text {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}
</style>
