<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { assistPaperSelection, saveSelectionKnowledge } from '@/api/annotation'
import { isApiError } from '@/request/error'
import type { AssistAction } from '@/types/annotation'
import EmptyState from '@/components/common/EmptyState.vue'

/** 保存为知识时的标题兜底长度：取选中文本前 24 字 */
const TITLE_PREVIEW = 24
/** 对话记录本地保存上限，避免历史过长拖慢面板 */
const MAX_MESSAGES = 40
/** 对话记录按文献分别保存在浏览器本地，关闭浮窗或刷新后仍可回看 */
const CHAT_STORAGE_PREFIX = 'kg.reader.ai.chat.'

const ACTIONS: ReadonlyArray<{ label: string; action: AssistAction }> = [
  { label: '解释', action: 'EXPLAIN' },
  { label: '总结', action: 'SUMMARIZE' },
  { label: '翻译', action: 'TRANSLATE' },
]

const ACTION_LABELS: Record<AssistAction, string> = {
  EXPLAIN: '解释选中内容',
  SUMMARIZE: '总结选中内容',
  TRANSLATE: '翻译选中内容',
  ASK: '追问',
}

interface Props {
  paperId: number
  pageNumber: number
  /** 为 0 表示当前未关联项目，此时禁止保存为知识 */
  projectId: number
  /** 当前选中文本，由阅读器在选区变化时传入 */
  selectedText: string
}

const props = defineProps<Props>()

/** 一次提问的上下文：回答与重试都基于提问时的选区，不受后续换选影响 */
interface ChatContext {
  action: AssistAction
  question?: string
  quote: string
  pageNumber: number
}

interface ChatMessage {
  id: number
  role: 'USER' | 'ASSISTANT'
  text: string
  status: 'LOADING' | 'DONE' | 'ERROR'
  context: ChatContext
  error?: string
  createdAt: number
}

const messages = ref<ChatMessage[]>([])
const askQuestion = ref('')
const loading = ref(false)
const saving = ref(false)
const listRef = ref<HTMLElement | null>(null)
let messageSeq = 0

const hasSelection = computed(() => props.selectedText.trim().length > 0)
const canSave = computed(() => hasSelection.value && props.projectId > 0)
const hasMessages = computed(() => messages.value.length > 0)

/** 保存为知识时优先带上最近一条已完成的 AI 回答 */
const lastAnswer = computed(() => {
  for (let index = messages.value.length - 1; index >= 0; index -= 1) {
    const item = messages.value[index]
    if (item && item.role === 'ASSISTANT' && item.status === 'DONE' && item.text) {
      return item.text
    }
  }
  return ''
})

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function buildTitle(text: string): string {
  const flat = text.replace(/\s+/g, ' ').trim()
  return flat.length > TITLE_PREVIEW ? flat.slice(0, TITLE_PREVIEW) : flat
}

function storageKey(): string {
  return `${CHAT_STORAGE_PREFIX}${props.paperId}`
}

/** 读取本地对话记录：丢弃未完成的加载态消息，避免刷新后一直停在生成中 */
function loadMessages(): void {
  messages.value = []
  if (!props.paperId) {
    return
  }
  try {
    const raw = localStorage.getItem(storageKey())
    if (!raw) {
      return
    }
    const parsed = JSON.parse(raw) as ChatMessage[]
    if (!Array.isArray(parsed)) {
      return
    }
    messages.value = parsed
      .filter(
        (item) =>
          item &&
          (item.role === 'USER' || item.role === 'ASSISTANT') &&
          typeof item.text === 'string' &&
          item.status !== 'LOADING',
      )
      .slice(-MAX_MESSAGES)
  } catch {
    // 本地记录损坏时从空对话开始，不影响继续提问
  }
}

function persistMessages(): void {
  try {
    const plain = messages.value.slice(-MAX_MESSAGES)
    localStorage.setItem(storageKey(), JSON.stringify(plain))
  } catch {
    // 本地存储不可用时只保留当前会话内的记录
  }
}

function nextMessageId(): number {
  messageSeq += 1
  return Date.now() * 1000 + messageSeq
}

function pushUserMessage(text: string, context: ChatContext): void {
  messages.value.push({
    id: nextMessageId(),
    role: 'USER',
    text,
    status: 'DONE',
    context,
    createdAt: Date.now(),
  })
}

function pushAssistantMessage(context: ChatContext): ChatMessage {
  const message: ChatMessage = {
    id: nextMessageId(),
    role: 'ASSISTANT',
    text: '',
    status: 'LOADING',
    context,
    createdAt: Date.now(),
  }
  messages.value.push(message)
  return message
}

/** 请求一次选区 AI 回答：问题与回答成对写入对话记录 */
async function requestAnswer(message: ChatMessage): Promise<void> {
  const { context } = message
  loading.value = true
  message.status = 'LOADING'
  message.error = ''
  message.text = ''
  try {
    const result = await assistPaperSelection(props.paperId, {
      action: context.action,
      selectedText: context.quote,
      pageNumber: context.pageNumber,
      question: context.action === 'ASK' ? context.question : undefined,
    })
    message.text = result.text
    message.status = 'DONE'
  } catch (error) {
    message.status = 'ERROR'
    message.error = resolveErrorMessage(error, 'AI 处理失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

/** 发起提问：快捷动作与输入框提问共用同一套对话记录；ASK 未选中文本时针对全文提问 */
async function ask(action: AssistAction, question?: string): Promise<void> {
  const quote = props.selectedText.trim()
  const trimmedQuestion = question?.trim() ?? ''
  if (action !== 'ASK' && !quote) {
    ElMessage.warning('请先在 PDF 中选中文本')
    return
  }
  if (action === 'ASK' && !trimmedQuestion) {
    ElMessage.warning('请输入提问内容')
    return
  }
  if (!props.paperId || loading.value) {
    return
  }
  const context: ChatContext = {
    action,
    question: trimmedQuestion || undefined,
    quote,
    pageNumber: props.pageNumber,
  }
  pushUserMessage(action === 'ASK' ? trimmedQuestion : ACTION_LABELS[action], context)
  const message = pushAssistantMessage(context)
  await requestAnswer(message)
  if (action === 'ASK') {
    askQuestion.value = ''
  }
}

/** 对外暴露的快捷动作入口：由阅读器工具条转发解释 / 总结 / 翻译 */
async function run(action: AssistAction, question?: string): Promise<void> {
  await ask(action, question)
}

function sendQuestion(): void {
  void ask('ASK', askQuestion.value)
}

function retryMessage(message: ChatMessage): void {
  if (message.status !== 'ERROR' || loading.value) {
    return
  }
  void requestAnswer(message)
}

/** 清空对话记录：选中文本本身由父组件控制 */
function clear(): void {
  messages.value = []
  askQuestion.value = ''
}

/** 保存为知识：有 AI 回答时以回答为主体，并附带原文引用 */
async function saveAsKnowledge(): Promise<void> {
  const text = props.selectedText.trim()
  if (!text) {
    ElMessage.warning('请先在 PDF 中选中文本')
    return
  }
  if (props.projectId <= 0) {
    ElMessage.warning('当前文献未关联项目，无法保存为知识')
    return
  }
  if (saving.value) {
    return
  }
  saving.value = true
  try {
    const content = lastAnswer.value ? `${lastAnswer.value}\n\n> 原文：${text}` : text
    await saveSelectionKnowledge(props.projectId, props.paperId, {
      title: buildTitle(text),
      content,
      pageNumber: props.pageNumber,
      selectedText: text,
    })
    ElMessage.success('已保存为待审核知识，可在项目知识库中查看')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '保存失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}

watch(messages, persistMessages, { deep: true })

/** 新消息或回答更新后滚动到对话底部 */
watch(
  () => messages.value.map((item) => `${item.status}-${item.text.length}`).join('|'),
  async () => {
    await nextTick()
    const element = listRef.value
    if (element) {
      element.scrollTop = element.scrollHeight
    }
  },
)

// 切换文献后载入该文献自己的对话记录
watch(
  () => props.paperId,
  () => {
    askQuestion.value = ''
    loadMessages()
  },
)

loadMessages()

defineExpose({ run, saveAsKnowledge, clear })
</script>

<template>
  <section class="ai-panel">
    <header class="ai-header">
      <h3 class="ai-title">AI 助手</h3>
      <el-button v-if="hasMessages" link size="small" @click="clear">清空</el-button>
    </header>

    <div class="ai-selection">
      <p class="ai-section-label">{{ hasSelection ? '当前选中' : '提问范围' }}</p>
      <p v-if="hasSelection" class="ai-quote">{{ selectedText }}</p>
      <p v-else class="ai-hint">
        未选中文本：直接在下方输入问题即可针对论文全文提问；选中文本后可解释、总结、翻译或存为知识
      </p>
    </div>

    <div class="ai-actions">
      <el-button
        v-for="item in ACTIONS"
        :key="item.action"
        size="small"
        :disabled="!hasSelection || loading"
        @click="run(item.action)"
      >
        {{ item.label }}
      </el-button>
      <el-button size="small" type="primary" :loading="saving" :disabled="!canSave" @click="saveAsKnowledge">
        保存为知识
      </el-button>
    </div>
    <p v-if="!canSave" class="ai-hint">
      {{ hasSelection ? '当前文献未关联项目，暂不能保存为知识' : '选中文本后可保存为知识' }}
    </p>

    <div ref="listRef" class="chat-list">
      <EmptyState
        v-if="!hasMessages"
        title="暂无 AI 结果"
        description="选中文本后点击解释 / 总结 / 翻译，或在下方输入问题，对话会记录在这里"
      />
      <div
        v-for="message in messages"
        :key="message.id"
        class="chat-message"
        :class="message.role === 'USER' ? 'is-user' : 'is-assistant'"
      >
        <p v-if="message.role === 'USER' && message.context.quote" class="chat-quote">
          引用：{{ message.context.quote }}
        </p>
        <p v-else-if="message.role === 'USER'" class="chat-quote">全文提问</p>
        <template v-if="message.role === 'ASSISTANT'">
          <p v-if="message.status === 'LOADING'" class="chat-pending">正在思考…</p>
          <p v-else-if="message.status === 'ERROR'" class="chat-error">
            <span>{{ message.error || '回答失败，请稍后重试' }}</span>
            <el-button link type="primary" size="small" @click="retryMessage(message)">重试</el-button>
          </p>
          <div v-else class="chat-bubble">{{ message.text }}</div>
        </template>
        <div v-else class="chat-bubble">{{ message.text }}</div>
      </div>
    </div>

    <div class="chat-input">
      <el-input
        v-model="askQuestion"
        :placeholder="hasSelection ? '针对选中文本继续追问' : '输入问题，针对论文全文提问'"
        :disabled="loading"
        @keyup.enter="sendQuestion"
      />
      <el-button
        class="chat-send"
        type="primary"
        :disabled="loading || !askQuestion.trim()"
        @click="sendQuestion"
      >
        发送
      </el-button>
    </div>
  </section>
</template>

<style scoped>
.ai-panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  height: 100%;
  min-height: 0;
  padding: var(--space-4);
}

.ai-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.ai-title {
  margin: 0;
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.ai-selection {
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.ai-section-label {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.ai-quote {
  margin: 0;
  max-height: 120px;
  overflow: auto;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.ai-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.ai-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

/* 对话记录：用户提问靠右、AI 回答靠左，与常见助手浮窗一致 */
.chat-list {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: var(--space-3);
  min-height: 0;
  padding: var(--space-1) 0;
  overflow: auto;
}

.chat-message {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.chat-message.is-user {
  align-items: flex-end;
}

.chat-quote {
  display: -webkit-box;
  max-width: 88%;
  margin: 0;
  overflow: hidden;
  font-size: 11px;
  line-height: 1.5;
  color: var(--color-text-tertiary);
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.chat-bubble {
  max-width: 88%;
  padding: 8px 12px;
  font-size: 13px;
  line-height: 1.65;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  border-radius: 12px;
}

.is-user .chat-bubble {
  color: #fbfaf6;
  background-color: #2b2a26;
  border-bottom-right-radius: 4px;
}

.is-assistant .chat-bubble {
  color: #2b2a26;
  background-color: #fff;
  border: 1px solid rgba(28, 32, 38, 0.08);
  border-bottom-left-radius: 4px;
}

.chat-pending {
  margin: 0;
  font-size: 12px;
  color: var(--color-text-tertiary);
}

.chat-error {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  margin: 0;
  font-size: 12px;
  color: var(--color-danger);
}

.chat-input {
  display: flex;
  flex: none;
  gap: var(--space-2);
  align-items: center;
  padding-top: var(--space-1);
}

/* 追问输入行放大：更高的圆角输入框与发送按钮，便于阅读和点击 */
.chat-input :deep(.el-input__wrapper) {
  min-height: 42px;
  padding: 0 14px;
  border-radius: 21px;
}

.chat-input :deep(.el-input__inner) {
  font-size: 14px;
}

.chat-send {
  flex: none;
  height: 42px;
  padding: 0 18px;
  font-size: 13px;
  border-radius: 21px;
}
</style>
