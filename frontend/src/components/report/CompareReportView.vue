<script setup lang="ts">
import { computed } from 'vue'

type Dict = Record<string, unknown>

interface CompareEntry {
  key: string
  title: string
  metaTags: string[]
  paragraphs: string[]
  conclusion: string
}

interface ProsConsGroup {
  label: string
  items: string[]
  ai: boolean
}

interface ProsConsEntry {
  key: string
  title: string
  groups: ProsConsGroup[]
}

interface CompareSection {
  key: string
  title: string
  tone: string
  entries: CompareEntry[]
}

const props = defineProps<{
  content: Dict
}>()

function isDict(value: unknown): value is Dict {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function asText(value: unknown): string {
  return typeof value === 'string' ? value.trim() : ''
}

function asStringList(value: unknown): string[] {
  if (!Array.isArray(value)) {
    return []
  }
  return value
    .filter((item): item is string | number | boolean => ['string', 'number', 'boolean'].includes(typeof item))
    .map((item) => String(item).trim())
    .filter(Boolean)
}

function parseHeading(heading: string): { title: string; metaTags: string[] } {
  const raw = heading.trim()
  const metaTags: string[] = []
  let title = raw
  const bracketMatch = raw.match(/^【(.*?)】(.*)$/)
  if (bracketMatch) {
    title = bracketMatch[1].trim() || raw
    let rest = bracketMatch[2].trim()
    if (rest.startsWith('（') && rest.endsWith('）')) {
      rest = rest.slice(1, -1).trim()
    }
    if (rest) {
      metaTags.push(...rest.split(/[·｜|]/).map((item) => item.trim()).filter(Boolean))
    }
  }
  if (title.includes('｜')) {
    const [first, ...others] = title.split('｜')
    const rest = others.join('｜').trim()
    if (first.trim()) {
      title = first.trim()
    }
    if (rest) {
      metaTags.unshift(rest)
    }
  }
  return { title, metaTags }
}

function parseMapEntries(raw: unknown): CompareEntry[] {
  if (!isDict(raw)) {
    return []
  }
  return Object.entries(raw).map(([heading, value], index) => {
    const { title, metaTags } = parseHeading(heading)
    const paragraphs: string[] = []
    let conclusion = ''
    for (const line of asStringList(value)) {
      if (line.startsWith('【对比结论】')) {
        conclusion = line.replace(/^【对比结论】\s*/, '')
      } else {
        paragraphs.push(line)
      }
    }
    return {
      key: `${heading}-${index}`,
      title,
      metaTags,
      paragraphs,
      conclusion,
    }
  })
}

function parseProsCons(raw: unknown): ProsConsEntry[] {
  if (!isDict(raw)) {
    return []
  }
  return Object.entries(raw).map(([heading, value], index) => {
    const groups: ProsConsGroup[] = []
    if (isDict(value)) {
      for (const [label, items] of Object.entries(value)) {
        const list = asStringList(items)
        if (list.length) {
          groups.push({ label, items: list, ai: label.includes('AI') })
        }
      }
    }
    return {
      key: `${heading}-${index}`,
      title: heading,
      groups,
    }
  })
}

const graphNotice = computed(() => asText(props.content.graphNotice))
const analysisBasis = computed(() => asText(props.content.analysisBasis))
const overallSummary = computed(() => asText(props.content.overallSummary))
const sourceLines = computed(() => asStringList(props.content.sources))

const mapSections = computed<CompareSection[]>(() => {
  const definitions: Array<{ key: string; title: string; tone: string }> = [
    { key: 'commonMethods', title: '共同研究方法对比', tone: 'method' },
    { key: 'researchRelations', title: '跨论文研究关系与方法演进', tone: 'background' },
    { key: 'dataProcessingComparison', title: '数据处理对比', tone: 'experiment' },
    { key: 'experimentComparison', title: '实验技术对比', tone: 'method' },
  ]
  return definitions
    .map((definition) => ({
      ...definition,
      entries: parseMapEntries(props.content[definition.key]),
    }))
    .filter((section) => section.entries.length > 0)
})

const prosConsEntries = computed(() => parseProsCons(props.content.paperProsCons))

function isPlaceholderEntry(entry: CompareEntry): boolean {
  return entry.title === '说明' && entry.paragraphs.length > 0 && !entry.conclusion
}
</script>

<template>
  <article class="compare-report">
    <p v-if="graphNotice" class="report-notice">{{ graphNotice }}</p>

    <section v-if="analysisBasis" class="report-section tone-neutral">
      <header class="section-head">
        <h3 class="section-title">分析依据</h3>
      </header>
      <p class="section-body">{{ analysisBasis }}</p>
    </section>

    <section
      v-for="section in mapSections"
      :key="section.key"
      class="report-section"
      :class="`tone-${section.tone}`"
    >
      <header class="section-head">
        <h3 class="section-title">{{ section.title }}</h3>
      </header>
      <div
        v-if="section.entries.length === 1 && isPlaceholderEntry(section.entries[0])"
        class="section-body"
      >
        {{ section.entries[0].paragraphs.join(' ') }}
      </div>
      <div v-else class="entry-list">
        <div v-for="entry in section.entries" :key="entry.key" class="compare-card">
          <div class="card-head">
            <h4 class="card-title">{{ entry.title }}</h4>
            <span v-if="entry.metaTags.length" class="card-tags">
              <span v-for="tag in entry.metaTags" :key="tag" class="card-tag">{{ tag }}</span>
            </span>
          </div>
          <div v-if="entry.paragraphs.length" class="paragraph-list">
            <p v-for="(paragraph, index) in entry.paragraphs" :key="index" class="card-paragraph">
              {{ paragraph }}
            </p>
          </div>
          <div v-if="entry.conclusion" class="conclusion-box">
            <span class="conclusion-label">对比结论</span>
            <p class="conclusion-text">{{ entry.conclusion }}</p>
          </div>
        </div>
      </div>
    </section>

    <section v-if="prosConsEntries.length" class="report-section tone-limitation">
      <header class="section-head">
        <h3 class="section-title">各论文优缺点与局限</h3>
      </header>
      <div class="entry-list">
        <div v-for="entry in prosConsEntries" :key="entry.key" class="compare-card">
          <div class="card-head">
            <h4 class="card-title">{{ entry.title }}</h4>
          </div>
          <div v-if="entry.groups.length" class="group-list">
            <div
              v-for="group in entry.groups"
              :key="group.label"
              class="pros-group"
              :class="{ 'is-ai': group.ai }"
            >
              <span class="pros-group-label">{{ group.label }}</span>
              <ul class="pros-list">
                <li v-for="(item, index) in group.items" :key="index">{{ item }}</li>
              </ul>
            </div>
          </div>
        </div>
      </div>
    </section>

    <section v-if="overallSummary" class="report-section tone-background">
      <header class="section-head">
        <h3 class="section-title">综合对比结论</h3>
      </header>
      <p class="section-body">{{ overallSummary }}</p>
    </section>

    <section v-if="sourceLines.length" class="report-section tone-neutral">
      <header class="section-head">
        <h3 class="section-title">来源证据</h3>
      </header>
      <details class="source-details">
        <summary>原文证据（{{ sourceLines.length }}）</summary>
        <ul class="source-list">
          <li v-for="(line, index) in sourceLines" :key="index" class="source-item">{{ line }}</li>
        </ul>
      </details>
    </section>
  </article>
</template>

<style scoped>
.compare-report {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.report-notice {
  margin: 0;
  padding: 8px 12px;
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: #8a6d3b;
  background-color: #f8f1e4;
  border-radius: 8px;
}

.report-section {
  --section-tone: var(--color-secondary);
  --section-soft: var(--color-bg-subtle);
  --section-border: var(--color-border);
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: 16px 18px;
  background-color: var(--section-soft);
  border: 1px solid var(--section-border);
  border-radius: 12px;
}

.report-section.tone-background {
  --section-tone: var(--graph-board-background);
  --section-soft: var(--graph-board-background-soft);
  --section-border: var(--graph-board-background-border);
}

.report-section.tone-method {
  --section-tone: var(--graph-board-method);
  --section-soft: var(--graph-board-method-soft);
  --section-border: var(--graph-board-method-border);
}

.report-section.tone-experiment {
  --section-tone: var(--graph-board-experiment);
  --section-soft: var(--graph-board-experiment-soft);
  --section-border: var(--graph-board-experiment-border);
}

.report-section.tone-limitation {
  --section-tone: var(--graph-board-limitation);
  --section-soft: var(--graph-board-limitation-soft);
  --section-border: var(--graph-board-limitation-border);
}

.section-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.section-title {
  margin: 0;
  font-size: var(--font-size-md);
  font-weight: var(--font-weight-bold);
  line-height: 1.4;
  color: var(--section-tone);
}

.section-body {
  margin: 0;
  padding: 10px 12px;
  font-size: var(--font-size-sm);
  line-height: 1.8;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
  background-color: #fff;
  border: 1px solid var(--section-border);
  border-radius: 8px;
}

.entry-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.compare-card {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px 14px;
  background-color: #fff;
  border: 1px solid var(--section-border);
  border-radius: 10px;
}

.card-head {
  display: flex;
  align-items: flex-start;
  flex-wrap: wrap;
  gap: 8px;
}

.card-title {
  margin: 0;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  line-height: 1.55;
  color: var(--color-text-primary);
  word-break: break-word;
}

.card-tags {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  padding-top: 1px;
}

.card-tag {
  display: inline-flex;
  align-items: center;
  padding: 1px 8px;
  font-size: var(--font-size-2xs);
  line-height: 1.6;
  color: var(--section-tone);
  background-color: var(--section-soft);
  border: 1px solid var(--section-border);
  border-radius: 999px;
  white-space: nowrap;
}

.paragraph-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.card-paragraph {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: 1.75;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
}

.conclusion-box {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 8px 10px;
  background-color: var(--section-soft);
  border: 1px solid var(--section-border);
  border-radius: 8px;
}

.conclusion-label {
  flex-shrink: 0;
  margin-top: 1px;
  padding: 0 6px;
  font-size: var(--font-size-2xs);
  line-height: 1.6;
  color: var(--section-tone);
  background-color: #fff;
  border: 1px solid var(--section-border);
  border-radius: 6px;
}

.conclusion-text {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: 1.7;
  color: var(--color-text-primary);
  white-space: pre-wrap;
  word-break: break-word;
}

.group-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.pros-group {
  padding: 8px 10px;
  background-color: var(--section-soft);
  border: 1px solid var(--section-border);
  border-radius: 8px;
}

.pros-group.is-ai {
  background-color: #f8f1e4;
  border-color: #eadfc8;
}

.pros-group-label {
  display: inline-flex;
  margin-bottom: 4px;
  padding: 0 6px;
  font-size: var(--font-size-2xs);
  line-height: 1.6;
  color: var(--section-tone);
  background-color: #fff;
  border: 1px solid var(--section-border);
  border-radius: 6px;
}

.pros-group.is-ai .pros-group-label {
  color: #8a6d3b;
  border-color: #eadfc8;
}

.pros-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin: 0;
  padding-left: 16px;
  font-size: var(--font-size-xs);
  line-height: 1.7;
  color: var(--color-text-secondary);
}

.source-details {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.source-details summary {
  color: var(--section-tone);
  cursor: pointer;
  user-select: none;
}

.source-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin: 8px 0 0;
  padding: 0;
  list-style: none;
}

.source-item {
  padding: 8px 10px;
  font-size: var(--font-size-xs);
  line-height: 1.7;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
  background-color: #fff;
  border-left: 2px solid var(--section-border);
  border-radius: 6px;
}
</style>
