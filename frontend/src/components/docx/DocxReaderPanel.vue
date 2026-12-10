<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchPaperParagraphs } from '@/api/paper'
import { fetchAgentRun } from '@/api/agent'
import { createDocumentAction } from '@/api/documentAction'
import { useChatRun } from '@/composables/useChatRun'
import { AGENT_FEATURES } from '@/config/features'
import { isApiError } from '@/request/error'
import type { Paper, PaperParagraphItem } from '@/types/paper'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

interface Props {
  paper: Paper
  /** 为 0 表示未关联项目，选区提问不可用 */
  projectId: number
  /** 引用跳转目标段落序号 */
  initialParagraph?: number
}

const props = withDefaults(defineProps<Props>(), { initialParagraph: 0 })

const router = useRouter()
const chatRun = useChatRun()

const paragraphs = ref<PaperParagraphItem[]>([])
const loading = ref(true)
const loadError = ref('')

/** 当前选区：段落序号 + 字符偏移 + 标题路径 */
const currentSelection = ref<{
  paragraphIndex: number
  charOffset: number
  titlePath: string | null
  text: string
} | null>(null)
const question = ref('')
const submitting = ref(false)
const runId = ref<number | null>(null)
const conversationId = ref<number | null>(null)

const canAsk = computed(() =>
  props.projectId > 0
  && currentSelection.value !== null
  && question.value.trim().length > 0
  && !submitting.value
  && !chatRun.running.value,
)
const agentRunning = computed(() => chatRun.running.value)
const agentContent = computed(() => chatRun.content.value)
const agentCitations = computed(() => chatRun.citations.value)
const agentError = computed(() => chatRun.errorMessage.value)
const agentStageText = computed(() =>
  chatRun.stage.value ? `正在${chatRun.stage.value}…` : '正在生成回答…',
)

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

/** 标题判定：标题路径的最后一段等于段落正文 */
function isHeading(item: PaperParagraphItem): boolean {
  if (!item.headingPath) {
    return false
  }
  const parts = item.headingPath.split(' > ')
  return parts[parts.length - 1] === item.text
}

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    paragraphs.value = await fetchPaperParagraphs(props.paper.id)
    if (props.initialParagraph > 0) {
      await nextTick()
      jumpToParagraph(props.initialParagraph)
    }
  } catch (error) {
    loadError.value = messageOf(error, '段落加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

/**
 * 段落内选区：以段落元素为基准计算字符偏移，
 * 与后端 DOCX 选区契约（段落序号 + 字符偏移）一致。
 */
function captureSelection(item: PaperParagraphItem, event: MouseEvent): void {
  const element = event.currentTarget as HTMLElement
  const selection = window.getSelection()
  if (!selection || selection.isCollapsed) {
    return
  }
  const range = selection.getRangeAt(0)
  if (!element.contains(range.commonAncestorContainer)) {
    return
  }
  const prefix = range.cloneRange()
  prefix.selectNodeContents(element)
  prefix.setEnd(range.startContainer, range.startOffset)
  const text = selection.toString().trim()
  if (!text) {
    return
  }
  currentSelection.value = {
    paragraphIndex: item.index,
    charOffset: prefix.toString().length,
    titlePath: item.headingPath,
    text,
  }
}

async function askSelection(): Promise<void> {
  const selection = currentSelection.value
  if (!selection) {
    ElMessage.warning('请先在段落中选中文本')
    return
  }
  if (props.projectId <= 0) {
    ElMessage.warning('当前文献未关联项目，无法发起选区提问')
    return
  }
  if (!question.value.trim()) {
    ElMessage.warning('请输入要问的问题')
    return
  }
  submitting.value = true
  try {
    const result = await createDocumentAction({
      projectId: props.projectId,
      paperId: props.paper.id,
      action: 'SELECTION_ASK',
      question: question.value.trim(),
      selection: {
        pageFrom: null,
        text: selection.text,
        paragraphIndex: selection.paragraphIndex,
        charOffset: selection.charOffset,
        titlePath: selection.titlePath,
      },
    })
    if (result.runId === null) {
      ElMessage.error('选区提问未返回运行编号，请稍后重试')
      return
    }
    runId.value = result.runId
    conversationId.value = null
    chatRun.start(result.runId)
  } catch (error) {
    ElMessage.error(messageOf(error, '选区提问失败，请稍后重试'))
  } finally {
    submitting.value = false
  }
}

async function syncConversation(): Promise<void> {
  if (runId.value === null) {
    return
  }
  try {
    const detail = await fetchAgentRun(runId.value)
    conversationId.value = detail.conversationId
  } catch {
    conversationId.value = null
  }
}

function jumpToParagraph(index: number): void {
  const target = document.querySelector(`[data-paragraph="${index}"]`)
  if (target) {
    target.scrollIntoView({ behavior: 'smooth', block: 'center' })
  }
}

function jumpToCitation(index: number | null): void {
  if (index) {
    jumpToParagraph(index)
  }
}

function openConversation(): void {
  if (conversationId.value === null) {
    return
  }
  void router.push({
    name: 'assistant-conversation',
    params: { conversationId: conversationId.value },
  })
}

watch(
  () => chatRun.running.value,
  (value) => {
    if (!value && runId.value !== null) {
      void syncConversation()
    }
  },
)

onMounted(() => {
  void load()
})
</script>

<template>
  <section class="docx-reader">
    <header class="docx-header">
      <div class="docx-heading">
        <h2 class="docx-title">{{ paper.title }}</h2>
        <p class="docx-meta">Word 文档 · 段落级阅读（{{ paragraphs.length }} 段）</p>
      </div>
      <el-button size="small" @click="router.back()">返回</el-button>
    </header>

    <div class="docx-body">
      <main class="docx-document">
        <div v-if="loading" class="docx-state">
          <LoadingSkeleton :rows="8" />
        </div>
        <ErrorState v-else-if="loadError" :message="loadError" @retry="load" />
        <div v-else class="docx-paragraphs">
          <article
            v-for="item in paragraphs"
            :key="item.index"
            :data-paragraph="item.index"
            class="docx-paragraph"
            :class="{
              'is-heading': isHeading(item),
              'is-selected': currentSelection?.paragraphIndex === item.index,
            }"
          >
            <p class="docx-text" @mouseup="captureSelection(item, $event)">{{ item.text }}</p>
          </article>
        </div>
      </main>

      <aside class="docx-panel">
        <section class="panel-block">
          <h3 class="panel-title">选区提问</h3>
          <p v-if="currentSelection" class="panel-quote">{{ currentSelection.text }}</p>
          <p v-else class="panel-hint">在左侧任意段落中拖选文本后提问。</p>
          <p v-if="currentSelection?.titlePath" class="panel-meta">
            标题路径：{{ currentSelection.titlePath }} · 第 {{ currentSelection.paragraphIndex }} 段
            · 偏移 {{ currentSelection.charOffset }}
          </p>
          <el-input
            v-model="question"
            size="small"
            type="textarea"
            :rows="3"
            maxlength="2000"
            placeholder="例如：这段方法的核心贡献是什么？"
            @keydown.enter.exact.prevent="askSelection"
          />
          <el-button
            size="small"
            type="primary"
            class="panel-ask"
            :data-feature="AGENT_FEATURES.selectionAsk"
            :loading="submitting || agentRunning"
            :disabled="!canAsk"
            @click="askSelection"
          >
            选区提问
          </el-button>
          <p v-if="projectId <= 0" class="panel-hint">当前文献未关联项目，无法发起选区提问。</p>
        </section>

        <section v-if="runId !== null" class="panel-block">
          <h3 class="panel-title">回答</h3>
          <p v-if="agentRunning && !agentContent" class="panel-hint">{{ agentStageText }}</p>
          <p v-if="agentContent" class="panel-answer">{{ agentContent }}</p>
          <div v-if="agentCitations.length > 0" class="panel-citations">
            <button
              v-for="citation in agentCitations"
              :key="citation.id"
              type="button"
              class="citation-chip"
              @click="jumpToCitation(citation.paragraphIndex)"
            >
              第 {{ citation.paragraphIndex ?? '-' }} 段 · {{ citation.paperTitle }}
            </button>
          </div>
          <p v-if="agentError" class="panel-error">{{ agentError }}</p>
          <el-button
            v-if="conversationId !== null"
            link
            type="primary"
            size="small"
            @click="openConversation"
          >
            在对话中继续
          </el-button>
        </section>
      </aside>
    </div>
  </section>
</template>

<style scoped>
.docx-reader {
  display: flex;
  flex-direction: column;
  height: calc(100vh - var(--layout-header-height) - var(--space-6) * 2);
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.docx-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--color-border);
}

.docx-title {
  margin: 0;
  font-size: var(--font-size-lg);
  color: var(--color-text-primary);
}

.docx-meta {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.docx-body {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  flex: 1;
  min-height: 0;
}

.docx-document {
  padding: var(--space-5) var(--space-6);
  overflow-y: auto;
}

.docx-state {
  padding: var(--space-3);
}

.docx-paragraph {
  padding: var(--space-1) var(--space-2);
  border-left: 2px solid transparent;
  border-radius: var(--radius-sm);
}

.docx-paragraph.is-selected {
  background-color: var(--color-bg-page);
  border-left-color: var(--color-primary);
}

.docx-paragraph.is-heading .docx-text {
  margin-top: var(--space-3);
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.docx-text {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: 1.9;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
}

.docx-panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-4);
  overflow-y: auto;
  border-left: 1px solid var(--color-border);
}

.panel-block {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-bottom: var(--space-3);
  border-bottom: 1px dashed var(--color-border);
}

.panel-block:last-child {
  border-bottom: none;
}

.panel-title {
  margin: 0;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.panel-quote {
  margin: 0;
  max-height: 120px;
  padding: var(--space-2);
  overflow-y: auto;
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-sm);
}

.panel-hint,
.panel-meta {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.panel-ask {
  align-self: flex-start;
}

.panel-answer {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: 1.75;
  color: var(--color-text-primary);
  white-space: pre-wrap;
}

.panel-citations {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.citation-chip {
  padding: 1px var(--space-2);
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

.panel-error {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-danger);
}
</style>
