<script setup lang="ts">
import { computed } from 'vue'
import SingleReportPoint from './SingleReportPoint.vue'
import type { SingleReportContent, SingleReportSection } from './singleReportFormat'

const props = defineProps<{
  content: SingleReportContent
}>()

interface ReportSectionView {
  key: string
  title: string
  tone: string
  data: SingleReportSection
}

const sections = computed<ReportSectionView[]>(() => [
  {
    key: 'researchBackground',
    title: '研究背景（研究问题）',
    tone: 'background',
    data: props.content.researchBackground,
  },
  {
    key: 'researchMethods',
    title: '研究方法',
    tone: 'method',
    data: props.content.researchMethods,
  },
  {
    key: 'experimentalDesign',
    title: '实验设计',
    tone: 'experiment',
    data: props.content.experimentalDesign,
  },
  {
    key: 'paperConclusions',
    title: '论文结论',
    tone: 'limitation',
    data: props.content.paperConclusions,
  },
])
</script>

<template>
  <article class="single-report">
    <p v-if="content.graphNotice" class="report-notice">{{ content.graphNotice }}</p>

    <section
      v-for="section in sections"
      :key="section.key"
      class="report-section"
      :class="`tone-${section.tone}`"
    >
      <header class="section-head">
        <h3 class="section-title">{{ section.title }}</h3>
      </header>
      <p v-if="section.data.overview" class="section-overview">{{ section.data.overview }}</p>
      <div v-if="section.data.points.length" class="point-list">
        <SingleReportPoint v-for="(point, index) in section.data.points" :key="index" :point="point" />
      </div>
      <p v-else class="section-empty">知识图谱中暂未提取到相关内容</p>

      <div v-if="section.data.annotations?.length" class="section-annotations">
        <h4 class="annot-title">相关阅读批注</h4>
        <div v-for="(annotation, index) in section.data.annotations" :key="index" class="annotation-item">
          <span v-if="annotation.pageNumber" class="annotation-page">第 {{ annotation.pageNumber }} 页</span>
          <blockquote v-if="annotation.quote" class="annotation-quote">{{ annotation.quote }}</blockquote>
          <p v-if="annotation.comment" class="annotation-comment">
            <span class="annotation-label">批注</span>{{ annotation.comment }}
          </p>
        </div>
      </div>
    </section>

    <section v-if="content.extraAnnotations?.length" class="report-section tone-extra">
      <header class="section-head">
        <h3 class="section-title">其他阅读批注</h3>
      </header>
      <div class="annotation-list">
        <div
          v-for="(annotation, index) in content.extraAnnotations"
          :key="index"
          class="annotation-item"
        >
          <span v-if="annotation.pageNumber" class="annotation-page">第 {{ annotation.pageNumber }} 页</span>
          <blockquote v-if="annotation.quote" class="annotation-quote">{{ annotation.quote }}</blockquote>
          <p v-if="annotation.comment" class="annotation-comment">
            <span class="annotation-label">批注</span>{{ annotation.comment }}
          </p>
        </div>
      </div>
    </section>
  </article>
</template>

<style scoped>
.single-report {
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
  --section-tone: var(--color-border-strong);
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

.section-overview {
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

.point-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.section-empty {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.section-annotations {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-top: 10px;
  border-top: 1px dashed var(--color-border);
}

.annot-title {
  margin: 0;
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  color: var(--section-tone);
}

.annotation-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.annotation-item {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 10px 12px;
  background-color: #fff;
  border: 1px solid var(--section-border);
  border-radius: 8px;
}

.annotation-page {
  align-self: flex-start;
  padding: 1px 8px;
  font-size: var(--font-size-2xs);
  color: var(--section-tone);
  background-color: var(--section-soft);
  border: 1px solid var(--section-border);
  border-radius: 999px;
}

.annotation-quote {
  margin: 0;
  padding: 4px 10px;
  font-size: var(--font-size-xs);
  line-height: 1.7;
  color: var(--color-text-secondary);
  border-left: 2px solid var(--section-tone);
}

.annotation-comment {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: 1.7;
  color: var(--color-text-primary);
  white-space: pre-wrap;
  word-break: break-word;
}

.annotation-label {
  display: inline-block;
  margin-right: 6px;
  padding: 0 6px;
  font-size: var(--font-size-2xs);
  line-height: 1.6;
  color: var(--section-tone);
  background-color: var(--section-soft);
  border-radius: 6px;
}
</style>
