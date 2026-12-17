<script setup lang="ts">
import { computed } from 'vue'
import { ElMessage } from 'element-plus'
import type { ChatMessage, CitationItem, ClaimItem, GlossaryHit } from '@/types/assistant'
import type { FeedbackRating } from '@/types/feedback'

interface Props {
  message: ChatMessage
  content: string
  citations: CitationItem[]
  /** 本次回答中被重述的项目术语，空数组表示没有命中 */
  glossaryHits?: GlossaryHit[]
  /** 结论依据：FACT / SYNTHESIS / INFERENCE */
  claims?: ClaimItem[]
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
  claims: () => [],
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

function canAct(): boolean {
  return isAssistant() && !props.streaming && props.content.trim().length > 0
    && props.message.status !== 'FAILED'
}

function formatTime(value: string): string {
  return value ? value.replace('T', ' ').slice(0, 16) : ''
}

const CLAIM_KIND_TEXT: Record<string, string> = {
  FACT: '原文事实',
  SYNTHESIS: '跨证据归纳',
  INFERENCE: 'AI 推断',
}

function claimKindText(kind: string): string {
  return CLAIM_KIND_TEXT[kind] ?? '归纳'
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
        <p class="message-text">{{ content }}</p>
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

    <div v-if="isAssistant() && claims.length > 0" class="message-claims" data-feature="agent.claim-kind">
      <span class="claims-label">结论依据</span>
      <ul class="claims-list">
        <li v-for="(claim, index) in claims" :key="index" class="claim-item">
          <span class="claim-kind" :class="`claim-kind--${claim.kind.toLowerCase()}`">
            {{ claimKindText(claim.kind) }}
          </span>
          <span class="claim-text">{{ claim.text }}</span>
          <span v-if="claim.downgraded" class="claim-note">已降级为归纳</span>
        </li>
      </ul>
    </div>

    <div v-if="isAssistant() && citations.length > 0" class="message-citations">
      <button
        v-for="citation in citations"
        :key="citation.id"
        type="button"
        class="citation-chip"
        @click="emit('jump', citation)"
      >
        {{ citation.paperTitle || `文献 #${citation.paperId}` }} · 第 {{ citation.pageNumber }} 页
      </button>
    </div>

    <footer v-if="isAssistant() && canAct()" class="message-actions">
      <el-button v-if="isLastAssistant && message.status !== 'SUPERSEDED'" link type="primary" @click="emit('regenerate', message)">
        重新生成
      </el-button>
      <el-button link type="primary" @click="copyAnswer">复制</el-button>
      <el-button link type="primary" @click="emit('save', message)">保存为知识</el-button>
      <span class="message-feedback" :data-feature="'feedback.answer'">
        <el-button
          link
          :type="feedback === 'GOOD' ? 'primary' : 'default'"
          @click="emit('feedback', message, 'GOOD')"
        >
          有帮助
        </el-button>
        <el-button
          link
          :type="feedback === 'BAD' ? 'danger' : 'default'"
          @click="emit('feedback', message, 'BAD')"
        >
          需改进
        </el-button>
      </span>
    </footer>
  </article>
</template>

<style scoped>
.message {
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius-lg);
}

.message--assistant {
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
}

.message--user {
  background-color: var(--color-primary-light, var(--color-bg-page));
  border: 1px solid var(--color-border);
}

.message-header {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.message-role {
  font-weight: var(--font-weight-bold);
  color: var(--color-text-secondary);
}

.message-status {
  padding: 0 var(--space-1);
  color: var(--color-warning, #b88230);
  background-color: var(--color-bg-page);
  border-radius: var(--radius-sm);
}

.message-mode {
  padding: 0 var(--space-1);
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.message-mode.is-offline {
  color: var(--color-warning, #b88230);
  border-color: currentcolor;
}

.message-time {
  margin-left: auto;
}

.message-body {
  margin-top: var(--space-2);
}

.message-text {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: 1.75;
  color: var(--color-text-primary);
  white-space: pre-wrap;
  word-break: break-word;
}

.message-hint {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.message-hint--danger {
  color: var(--color-danger);
}

.message-citations {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-top: var(--space-3);
}

.message-glossary {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  align-items: center;
  margin-top: var(--space-2);
}

.glossary-label {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.glossary-chip {
  padding: 1px var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-page);
  border: 1px dashed var(--color-border-strong);
  border-radius: var(--radius-sm);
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

.message-claims {
  margin-top: var(--space-2);
  padding-top: var(--space-2);
  border-top: 1px dashed var(--color-border);
}

.claims-label {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.claims-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin: var(--space-1) 0 0;
  padding: 0;
  list-style: none;
}

.claim-item {
  display: flex;
  align-items: baseline;
  gap: var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.claim-kind {
  flex: none;
  padding: 0 var(--space-1);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.claim-kind--fact {
  color: var(--color-success, #2f9e44);
  border-color: currentcolor;
}

.claim-kind--synthesis {
  color: var(--color-primary);
  border-color: currentcolor;
}

.claim-kind--inference {
  color: var(--color-text-tertiary);
}

.claim-text {
  line-height: 1.6;
}

.claim-note {
  flex: none;
  color: var(--color-warning, #b88230);
}

.citation-chip {
  padding: 2px var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-primary);
  cursor: pointer;
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.citation-chip:hover {
  border-color: var(--color-primary);
}

.message-actions {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-top: var(--space-2);
}

.message-feedback {
  display: flex;
  align-items: center;
  gap: var(--space-1);
  margin-left: auto;
}
</style>
