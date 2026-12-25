<script setup lang="ts">
import { computed } from 'vue'
import { ElMessage } from 'element-plus'
import type { ChatMessage, CitationItem, GlossaryHit } from '@/types/assistant'
import type { FeedbackRating } from '@/types/feedback'
import { renderMarkdown } from '@/utils/markdown'

interface Props {
  message: ChatMessage
  content: string
  citations: CitationItem[]
  /** 本次回答中被重述的项目术语，空数组表示没有命中 */
  glossaryHits?: GlossaryHit[]
  /** 运行失败的可读原因与建议，优先于通用失败文案 */
  errorText?: string
  /** 当前用户对该回答的评价 */
  feedback?: FeedbackRating | null
  isLastAssistant: boolean
  streaming: boolean
  stageLabel: string
}

const props = withDefaults(defineProps<Props>(), {
  glossaryHits: () => [],
  feedback: null,
})

const emit = defineEmits<{
  regenerate: [message: ChatMessage]
  save: [message: ChatMessage]
  jump: [citation: CitationItem]
  feedback: [message: ChatMessage, rating: FeedbackRating]
}>()

const STATUS_TEXT: Record<string, string> = {
  STREAMING: '生成中',
  WAITING_CONFIRMATION: '等待确认',
  CANCELLED: '已停止',
  FAILED: '生成失败',
  SUPERSEDED: '已被新回答替代',
}

function statusText(): string {
  return STATUS_TEXT[props.message.status] ?? ''
}

function isAssistant(): boolean {
  return props.message.role === 'ASSISTANT'
}

/** 本次回答实际使用的模式：Mock 标记为离线演示，其余标记真实调用 */
const offlineMessage = computed(
  () => (props.message.modelName ?? '').toLowerCase().includes('mock'),
)
const modeLabel = computed(() => {
  if (!isAssistant() || !props.message.modelName) {
    return ''
  }
  return offlineMessage.value ? '离线演示' : '真实调用'
})

const renderedContent = computed(() => (isAssistant() ? renderMarkdown(props.content) : ''))

function canAct(): boolean {
  return isAssistant() && !props.streaming && props.content.trim().length > 0
    && props.message.status !== 'FAILED'
}

function formatTime(value: string): string {
  return value ? value.replace('T', ' ').slice(11, 16) : ''
}

async function copyAnswer(): Promise<void> {
  try {
    await navigator.clipboard.writeText(props.content)
    ElMessage.success('已复制回答')
  } catch {
    ElMessage.error('复制失败，请手动选择文本')
  }
}
</script>

<template>
  <article class="message" :class="isAssistant() ? 'message--assistant' : 'message--user'">
    <header class="message-header">
      <span class="message-role">{{ isAssistant() ? 'AI 助手' : '我' }}</span>
      <span v-if="statusText()" class="message-status">{{ statusText() }}</span>
      <span
        v-if="modeLabel"
        class="message-mode"
        :class="{ 'is-offline': offlineMessage }"
      >
        {{ modeLabel }}
      </span>
      <span class="message-time">{{ formatTime(message.createdAt) }}</span>
    </header>

    <div class="message-body">
      <template v-if="content">
        <div
          v-if="isAssistant()"
          class="message-markdown"
          v-html="renderedContent"
        ></div>
        <p v-else class="message-text">{{ content }}</p>
      </template>
      <p v-else-if="streaming" class="message-hint">
        {{ stageLabel ? `正在${stageLabel}…` : '正在生成…' }}
      </p>
      <p v-else-if="isAssistant() && message.status === 'CANCELLED'" class="message-hint">
        本次回答已停止，未生成内容
      </p>
      <p v-else-if="isAssistant() && message.status === 'FAILED'" class="message-hint message-hint--danger">
        {{ errorText || message.content || '生成失败，请重新生成' }}
      </p>
    </div>

    <div v-if="isAssistant() && glossaryHits.length > 0" class="message-glossary">
      <span class="glossary-label">术语重述</span>
      <el-popover
        v-for="hit in glossaryHits"
        :key="hit.id"
        trigger="click"
        placement="top"
        :width="260"
      >
        <template #reference>
          <button type="button" class="glossary-chip">{{ hit.term }}</button>
        </template>
        <p class="glossary-def">{{ hit.definition || '暂无释义' }}</p>
        <p class="glossary-meta">本次命中：{{ hit.matchedText }}</p>
      </el-popover>
    </div>

    <div v-if="isAssistant() && citations.length > 0" class="message-citations">
      <button
        v-for="citation in citations"
        :key="citation.id"
        type="button"
        class="citation-chip"
        :title="citation.evidenceText || '点击定位到原文页码'"
        @click="emit('jump', citation)"
      >
        {{ citation.evidenceType === 'RELATION'
          ? `关系 #${citation.relationId ?? '-'}`
          : `${citation.paperTitle || `文献 #${citation.paperId}`} · 第 ${citation.pageNumber ?? '-'} 页` }}
      </button>
    </div>

    <footer v-if="isAssistant() && canAct()" class="message-actions">
      <button
        v-if="isLastAssistant && message.status !== 'SUPERSEDED'"
        type="button"
        class="action-icon-btn"
        title="重新生成"
        aria-label="重新生成"
        @click="emit('regenerate', message)"
      >
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M20 11a8 8 0 1 0-2.3 5.7" />
          <path d="M20 4v7h-7" />
        </svg>
      </button>
      <button
        type="button"
        class="action-icon-btn"
        title="复制"
        aria-label="复制"
        @click="copyAnswer"
      >
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <rect x="9" y="9" width="11" height="11" rx="2" />
          <path d="M5 15V5a2 2 0 0 1 2-2h10" />
        </svg>
      </button>
      <button
        type="button"
        class="action-icon-btn"
        title="保存为知识"
        aria-label="保存为知识"
        @click="emit('save', message)"
      >
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M5 4h11a3 3 0 0 1 3 3v13H7a2 2 0 0 1-2-2z" />
          <path d="M12 8v6M9 11h6" />
        </svg>
      </button>
      <span class="message-feedback" :data-feature="'feedback.answer'">
        <button
          type="button"
          class="action-icon-btn"
          :class="{ 'is-good': feedback === 'GOOD' }"
          title="有帮助"
          aria-label="有帮助"
          @click="emit('feedback', message, 'GOOD')"
        >
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M7 10v10H4V10z" />
            <path d="M7 10l4-7a2 2 0 0 1 2 2v4h5a2 2 0 0 1 2 2.3l-1.2 6A2 2 0 0 1 16.8 20H7" />
          </svg>
        </button>
        <button
          type="button"
          class="action-icon-btn"
          :class="{ 'is-bad': feedback === 'BAD' }"
          title="需要改进"
          aria-label="需要改进"
          @click="emit('feedback', message, 'BAD')"
        >
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M17 14V4h3v10z" />
            <path d="M17 14l-4 7a2 2 0 0 1-2-2v-4H6a2 2 0 0 1-2-2.3l1.2-6A2 2 0 0 1 7.2 4H17" />
          </svg>
        </button>
      </span>
    </footer>
  </article>
</template>

<style scoped>
.message {
  display: flex;
  flex-direction: column;
  padding: 0;
}

.message--assistant {
  align-items: flex-start;
  width: 100%;
  background: transparent;
}

.message--user {
  align-items: flex-end;
  align-self: flex-end;
  max-width: min(78%, 680px);
  padding: 0;
  background: transparent;
}

.message-header {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 6px;
  font-size: 11px;
  color: var(--color-text-tertiary);
}

.message--user .message-header {
  justify-content: flex-end;
}

.message-role {
  display: none;
}

.message-status {
  padding: 0;
  color: var(--color-warning);
  background: transparent;
}

.message-mode {
  padding: 0 6px;
  font-size: 10px;
  color: var(--color-text-tertiary);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.message-mode.is-offline {
  color: var(--color-warning);
  border-color: currentcolor;
}

.message-time {
  margin-left: 0;
  opacity: 0.85;
}

.message-body {
  margin-top: 0;
}

.message--assistant .message-body {
  width: 100%;
}

.message--user .message-body {
  padding: 12px 18px;
  background-color: var(--color-primary-soft);
  border-radius: 22px;
}

.message-text {
  margin: 0;
  font-size: var(--font-size-base);
  line-height: 1.65;
  color: var(--color-text-primary);
  white-space: pre-wrap;
  word-break: break-word;
}

.message--user .message-text {
  color: var(--color-text-primary);
}

.message--assistant .message-text {
  font-size: 16px;
  line-height: 1.7;
}

.message-hint {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.message-hint--danger {
  color: var(--color-danger);
}

/* ---------- Markdown 正文 ---------- */
.message-markdown {
  font-size: 16px;
  line-height: 1.8;
  color: var(--color-text-primary);
  word-break: break-word;
}

.message-markdown :deep(.md-paragraph) {
  margin: 0 0 10px;
}

.message-markdown :deep(.md-paragraph:last-child) {
  margin-bottom: 0;
}

.message-markdown :deep(.md-heading) {
  margin: 18px 0 8px;
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-snug);
  color: var(--color-text-primary);
}

.message-markdown :deep(.md-heading:first-child) {
  margin-top: 0;
}

.message-markdown :deep(.md-heading-1) {
  font-size: 21px;
}

.message-markdown :deep(.md-heading-2) {
  font-size: 19px;
}

.message-markdown :deep(.md-heading-3),
.message-markdown :deep(.md-heading-4) {
  font-size: 17px;
}

.message-markdown :deep(.md-list) {
  margin: 0 0 10px;
  padding-left: 22px;
}

.message-markdown :deep(.md-list li) {
  margin: 3px 0;
}

.message-markdown :deep(.md-inline-code) {
  padding: 1px 5px;
  font-family: var(--font-family-mono);
  font-size: 0.9em;
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-sm);
}

.message-markdown :deep(.md-code-block) {
  margin: 0 0 12px;
  padding: var(--space-3) var(--space-4);
  overflow-x: auto;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-xs);
  line-height: 1.7;
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.message-markdown :deep(.md-quote) {
  margin: 0 0 12px;
  padding: 2px 0 2px var(--space-3);
  color: var(--color-text-secondary);
  border-left: 3px solid var(--color-border-strong);
}

.message-markdown :deep(.md-hr) {
  margin: 14px 0;
  border: none;
  border-top: 1px solid var(--color-border);
}

.message-markdown :deep(.md-table-wrap) {
  margin: 0 0 12px;
  overflow-x: auto;
}

.message-markdown :deep(.md-table) {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--font-size-sm);
}

.message-markdown :deep(.md-table th),
.message-markdown :deep(.md-table td) {
  padding: 6px 10px;
  text-align: left;
  border: 1px solid var(--color-border);
}

.message-markdown :deep(.md-table th) {
  font-weight: var(--font-weight-medium);
  background-color: var(--color-bg-subtle);
}

.message-markdown :deep(.md-link) {
  color: var(--color-primary);
  text-decoration: underline;
}

.message-markdown :deep(.md-math-inline) {
  padding: 0 3px;
  font-family: var(--font-family-display);
  font-style: italic;
}

.message-markdown :deep(.md-math-block) {
  margin: 0 0 12px;
  padding: var(--space-2) var(--space-3);
  overflow-x: auto;
  font-family: var(--font-family-display);
  font-size: var(--font-size-md);
  text-align: center;
  white-space: pre-wrap;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.message-citations {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
}

.message-glossary {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  align-items: center;
  margin-top: var(--space-2);
}

.glossary-label {
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.glossary-chip {
  padding: 1px var(--space-2);
  font-family: inherit;
  font-size: var(--font-size-2xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: transparent;
  border: 1px dashed var(--color-border-strong);
  border-radius: var(--radius-pill);
}

.glossary-chip:hover {
  color: var(--color-primary);
  border-color: var(--color-primary);
}

.glossary-def {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: 1.6;
  color: var(--color-text-primary);
}

.glossary-meta {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.citation-chip {
  padding: 1px 8px;
  font-family: inherit;
  font-size: var(--font-size-2xs);
  line-height: 20px;
  color: var(--color-primary);
  cursor: pointer;
  background-color: var(--color-primary-soft);
  border: 1px solid transparent;
  border-radius: var(--radius-pill);
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.citation-chip:hover {
  border-color: var(--color-primary-light-5);
}

.message-actions {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-top: 8px;
  opacity: 0.68;
  transition: opacity var(--duration-fast) var(--ease-standard);
}

.message--assistant:hover .message-actions,
.message--assistant:focus-within .message-actions {
  opacity: 1;
}

.message-feedback {
  display: flex;
  align-items: center;
  gap: 4px;
}

.action-icon-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  padding: 0;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
  transition:
    color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.action-icon-btn svg {
  width: 15px;
  height: 15px;
}

.action-icon-btn:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
}

.action-icon-btn.is-good {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
}

.action-icon-btn.is-bad {
  color: var(--color-danger);
  background-color: var(--color-bg-subtle);
}
</style>
