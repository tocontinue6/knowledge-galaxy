<script setup lang="ts">
import { computed } from 'vue'
import type { SingleReportPoint } from './singleReportFormat'

defineOptions({ name: 'SingleReportPoint' })

const props = withDefaults(
  defineProps<{
    point: SingleReportPoint
    depth?: number
  }>(),
  { depth: 0 },
)

const tags = computed(() => {
  const list: Array<{ text: string; tone: string }> = []
  if (props.point.knowledgeType) {
    list.push({ text: props.point.knowledgeType, tone: 'type' })
  }
  if (props.point.methodNature) {
    list.push({ text: props.point.methodNature, tone: 'method' })
  }
  if (
    props.point.claimNature &&
    (props.point.claimNature !== '作者明确陈述' ||
      props.point.knowledgeType === '不足与局限' ||
      props.point.knowledgeType === '未来研究方向')
  ) {
    list.push({
      text: props.point.claimNature,
      tone: props.point.claimNature === 'AI 分析' ? 'ai' : 'claim',
    })
  }
  return list
})
</script>

<template>
  <div class="report-point" :class="{ 'is-child': depth > 0 }">
    <div class="point-head">
      <h4 class="point-title">{{ point.title }}</h4>
      <span v-if="tags.length" class="point-tags">
        <span v-for="tag in tags" :key="`${tag.tone}-${tag.text}`" class="point-tag" :class="`is-${tag.tone}`">
          {{ tag.text }}
        </span>
      </span>
    </div>
    <p v-if="point.text" class="point-text">{{ point.text }}</p>
    <ul v-if="point.details?.length" class="point-details">
      <li v-for="(detail, index) in point.details" :key="index">{{ detail }}</li>
    </ul>
    <details v-if="point.evidenceItems?.length" class="point-evidence">
      <summary>原文证据（{{ point.evidenceItems.length }}）</summary>
      <ul class="evidence-list">
        <li v-for="(evidence, index) in point.evidenceItems" :key="index" class="evidence-item">
          <div class="evidence-meta">
            <span v-if="evidence.pageNumber">第 {{ evidence.pageNumber }} 页</span>
            <span v-if="evidence.evidenceNature">{{ evidence.evidenceNature }}</span>
            <span v-if="evidence.evidenceLevel">{{ evidence.evidenceLevel }}</span>
          </div>
          <p v-if="evidence.evidenceText" class="evidence-text">{{ evidence.evidenceText }}</p>
          <p v-if="evidence.reasoning" class="evidence-reason">推理依据：{{ evidence.reasoning }}</p>
        </li>
      </ul>
    </details>
    <div v-if="point.children?.length" class="point-children">
      <SingleReportPoint
        v-for="(child, index) in point.children"
        :key="index"
        :point="child"
        :depth="depth + 1"
      />
    </div>
  </div>
</template>

<style scoped>
.report-point {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px 14px;
  background-color: #fff;
  border: 1px solid var(--section-border, var(--color-border-subtle));
  border-radius: 10px;
}

.report-point.is-child {
  padding: 10px 12px;
  background-color: var(--section-soft, var(--color-bg-surface));
  border-color: var(--section-border, var(--color-border));
}

.point-head {
  display: flex;
  align-items: flex-start;
  flex-wrap: wrap;
  gap: 8px;
}

.point-title {
  margin: 0;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  line-height: 1.55;
  color: var(--color-text-primary);
}

.point-tags {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  padding-top: 1px;
}

.point-tag {
  display: inline-flex;
  align-items: center;
  padding: 1px 8px;
  font-size: var(--font-size-2xs);
  line-height: 1.6;
  color: var(--section-tone, var(--color-text-secondary));
  background-color: #fff;
  border: 1px solid var(--section-border, var(--color-border));
  border-radius: 999px;
  white-space: nowrap;
}

.point-tag.is-type {
  background-color: var(--section-soft, var(--color-primary-soft));
}

.point-tag.is-ai {
  color: #8a6d3b;
  background-color: #f8f1e4;
  border-color: #eadfc8;
}

.point-tag.is-claim {
  background-color: #fff;
}

.point-text {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: 1.8;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
}

.point-details {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin: 0;
  padding: 8px 10px;
  font-size: var(--font-size-xs);
  line-height: 1.7;
  color: var(--color-text-secondary);
  list-style: none;
  background-color: var(--section-soft, var(--color-bg-subtle));
  border: 1px solid var(--section-border, var(--color-border-subtle));
  border-radius: 8px;
}

.point-evidence {
  margin-top: 2px;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.point-evidence summary {
  color: var(--section-tone, var(--color-text-tertiary));
  cursor: pointer;
  user-select: none;
}

.point-evidence summary:hover {
  color: var(--color-primary);
}

.evidence-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 8px 0 0;
  padding: 0;
  list-style: none;
}

.evidence-item {
  padding: 8px 10px;
  background-color: #fff;
  border-left: 2px solid var(--section-border, var(--color-border-strong));
  border-radius: 6px;
}

.evidence-meta {
  display: flex;
  gap: 10px;
  margin-bottom: 4px;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.evidence-text,
.evidence-reason {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: 1.7;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
}

.evidence-reason {
  margin-top: 4px;
  color: var(--color-text-tertiary);
}

.point-children {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 4px;
  padding-left: 12px;
  border-left: 1px dashed var(--section-border, var(--color-border));
}
</style>
