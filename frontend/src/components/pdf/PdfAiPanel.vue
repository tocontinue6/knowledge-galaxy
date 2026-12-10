<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { assistPaperSelection, saveSelectionKnowledge } from '@/api/annotation'
import { fetchAgentRun } from '@/api/agent'
import { createDocumentAction } from '@/api/documentAction'
import { fetchTask } from '@/api/task'
import { useChatRun } from '@/composables/useChatRun'
import { usePolling } from '@/composables/usePolling'
import { AGENT_FEATURES } from '@/config/features'
import { isApiError } from '@/request/error'
import type { AssistAction, NormalizedRect } from '@/types/annotation'
import type { TaskStatus } from '@/types/task'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StateWrapper from '@/components/common/StateWrapper.vue'
import PaperArtifactsDialog from './PaperArtifactsDialog.vue'

/** 保存为知识时的标题兜底长度：取选中文本前 24 字 */
const TITLE_PREVIEW = 24
/** 后台总结任务轮询间隔，与摘要面板保持一致 */
const SUMMARY_POLL_INTERVAL_MS = 2000

const ACTIONS: ReadonlyArray<{ label: string; action: AssistAction }> = [
  { label: '解释', action: 'EXPLAIN' },
  { label: '总结', action: 'SUMMARIZE' },
  { label: '翻译', action: 'TRANSLATE' },
]

interface Props {
  paperId: number
  pageNumber: number
  /** 为 0 表示当前未关联项目，此时禁止保存为知识与选区提问 */
  projectId: number
  /** 当前选中文本，由阅读器在选区变化时传入 */
  selectedText: string
  /** 选区归一化坐标，随选区提问一起提交，便于回跳到原位置 */
  rects?: NormalizedRect[]
}

const props = withDefaults(defineProps<Props>(), { rects: () => [] })

const emit = defineEmits<{
  'jump-page': [pageNumber: number]
}>()

const router = useRouter()
const chatRun = useChatRun()

const loading = ref(false)
const errorMessage = ref('')
const answer = ref('')
const saving = ref(false)
const lastAction = ref<AssistAction>('EXPLAIN')
const lastQuestion = ref('')
const askQuestion = ref('')

/** 选区提问（Agent）：回答带页码引用，并写入会话供助手页继续追问 */
const agentQuestion = ref('')
const agentSubmitting = ref(false)
const agentRunId = ref<number | null>(null)
const agentConversationId = ref<number | null>(null)
const agentRunning = computed(() => chatRun.running.value)
const agentContent = computed(() => chatRun.content.value)
const agentCitations = computed(() => chatRun.citations.value)
const agentError = computed(() => chatRun.errorMessage.value)
const agentStageText = computed(() =>
  chatRun.stage.value ? `正在${chatRun.stage.value}…` : '正在生成回答…',
)

/** 全文总结：后台任务执行，命中缓存时直接返回已有摘要 */
const summarySubmitting = ref(false)
const summaryTaskId = ref<number | null>(null)
const summaryTaskStatus = ref<TaskStatus | ''>('')
const summaryCached = ref(false)
const summaryErrorMessage = ref('')
const summaryPolling = computed(() =>
  summaryTaskStatus.value === 'PENDING' || summaryTaskStatus.value === 'RUNNING',
)
const summaryReady = computed(() => summaryCached.value || summaryTaskStatus.value === 'COMPLETED')

/** 文档产物弹窗：全文翻译与链接收集共用 */
const artifactsVisible = ref(false)
const artifactsTab = ref<'translation' | 'links'>('translation')

function openArtifacts(tab: 'translation' | 'links'): void {
  if (props.projectId <= 0) {
    ElMessage.warning('当前文献未关联项目，无法使用文档产物')
    return
  }
  artifactsTab.value = tab
  artifactsVisible.value = true
}

const hasSelection = computed(() => props.selectedText.trim().length > 0)
const canSave = computed(() => hasSelection.value && props.projectId > 0)
const canAskAgent = computed(() =>
  hasSelection.value && props.projectId > 0 && !agentSubmitting.value && !agentRunning.value,
)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function buildTitle(text: string): string {
  const flat = text.replace(/\s+/g, ' ').trim()
  return flat.length > TITLE_PREVIEW ? flat.slice(0, TITLE_PREVIEW) : flat
}

/** 清空 AI 结果与错误，选中文本本身由父组件控制 */
function clear(): void {
  answer.value = ''
  errorMessage.value = ''
  clearAgent()
}

/** 选区变化后旧回答不再对应当前文本，同时断开运行事件流 */
function clearAgent(): void {
  chatRun.reset()
  agentRunId.value = null
  agentConversationId.value = null
  agentQuestion.value = ''
}

/** 执行选中文本 AI 处理：失败保留可重试的错误态 */
async function run(action: AssistAction, question?: string): Promise<void> {
  const text = props.selectedText.trim()
  if (!text) {
    ElMessage.warning('请先在 PDF 中选中文本')
    return
  }
  if (action === 'ASK' && (!question || !question.trim())) {
    ElMessage.warning('请输入追问内容')
    return
  }
  if (!props.paperId || loading.value) {
    return
  }
  lastAction.value = action
  lastQuestion.value = question?.trim() ?? ''
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await assistPaperSelection(props.paperId, {
      action,
      selectedText: text,
      pageNumber: props.pageNumber,
      question: action === 'ASK' ? lastQuestion.value : undefined,
    })
    answer.value = result.text
  } catch (error) {
    answer.value = ''
    errorMessage.value = resolveErrorMessage(error, 'AI 处理失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

/** 保存为知识：有 AI 结果时以结果为主体，并附带原文引用 */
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
    const content = answer.value ? `${answer.value}\n\n> 原文：${text}` : text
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

/**
 * 选区提问（Agent）：携带页码与选区坐标发起文档动作，
 * 回答通过运行事件流增量展示，并写入同一会话供助手页继续追问。
 */
async function askSelection(): Promise<void> {
  const text = props.selectedText.trim()
  if (!text) {
    ElMessage.warning('请先在 PDF 中选中文本')
    return
  }
  if (props.projectId <= 0) {
    ElMessage.warning('当前文献未关联项目，无法发起选区提问')
    return
  }
  const question = agentQuestion.value.trim()
  if (!question) {
    ElMessage.warning('请输入要问的问题')
    return
  }
  if (agentSubmitting.value || agentRunning.value) {
    return
  }
  agentSubmitting.value = true
  try {
    const result = await createDocumentAction({
      projectId: props.projectId,
      paperId: props.paperId,
      action: 'SELECTION_ASK',
      selection: {
        pageFrom: props.pageNumber,
        pageTo: props.pageNumber,
        text,
        rects: props.rects.map((rect) => [rect.x, rect.y, rect.width, rect.height]),
      },
      question,
    })
    if (result.runId === null) {
      ElMessage.error('选区提问未返回运行编号，请稍后重试')
      return
    }
    agentRunId.value = result.runId
    agentConversationId.value = null
    chatRun.start(result.runId)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '选区提问失败，请稍后重试'))
  } finally {
    agentSubmitting.value = false
  }
}

/** 运行结束后回查会话编号，提供「在对话中继续」入口 */
async function syncAgentConversation(): Promise<void> {
  if (agentRunId.value === null) {
    return
  }
  try {
    const detail = await fetchAgentRun(agentRunId.value)
    agentConversationId.value = detail.conversationId
  } catch {
    agentConversationId.value = null
  }
}

function openConversation(): void {
  if (agentConversationId.value === null) {
    return
  }
  void router.push({
    name: 'assistant-conversation',
    params: { conversationId: agentConversationId.value },
  })
}

function jumpToCitation(pageNumber: number | null): void {
  if (pageNumber) {
    emit('jump-page', pageNumber)
  }
}

/**
 * 总结全文：提交后台摘要任务；同文献且术语表未变时后端直接返回缓存产物，
 * 不会重复计费，界面提示「已使用缓存」。
 */
async function summarizePaper(): Promise<void> {
  if (props.projectId <= 0) {
    ElMessage.warning('当前文献未关联项目，无法发起总结')
    return
  }
  if (summarySubmitting.value || summaryPolling.value) {
    return
  }
  summarySubmitting.value = true
  summaryErrorMessage.value = ''
  summaryCached.value = false
  try {
    const result = await createDocumentAction({
      projectId: props.projectId,
      paperId: props.paperId,
      action: 'SUMMARIZE',
    })
    if (result.cached) {
      summaryCached.value = true
      ElMessage.success('已使用缓存摘要，未重复生成')
      return
    }
    summaryTaskId.value = result.taskId
    summaryTaskStatus.value = result.status === 'RUNNING' ? 'RUNNING' : 'PENDING'
    ElMessage.success('已提交后台总结任务，完成后将发送站内通知')
  } catch (error) {
    summaryErrorMessage.value = resolveErrorMessage(error, '发起总结失败，请稍后重试')
  } finally {
    summarySubmitting.value = false
  }
}

async function pollSummaryTask(): Promise<void> {
  const currentTaskId = summaryTaskId.value
  if (currentTaskId === null) {
    return
  }
  try {
    const task = await fetchTask(currentTaskId)
    summaryTaskStatus.value = task.status
    if (task.status === 'COMPLETED') {
      ElMessage.success('总结已完成，可在文献详情查看结构化摘要')
    } else if (task.status === 'FAILED' || task.status === 'CANCELLED') {
      summaryErrorMessage.value = task.errorMessage || '总结任务未完成，请稍后重试'
    }
  } catch (error) {
    summaryErrorMessage.value = resolveErrorMessage(error, '任务状态查询失败，请稍后重试')
  }
}

usePolling(summaryPolling, pollSummaryTask, SUMMARY_POLL_INTERVAL_MS)

/** 打开文献详情查看结构化摘要 */
function openSummary(): void {
  void router.push({
    name: 'literature-detail',
    params: { paperId: props.paperId },
    query: props.projectId > 0 ? { projectId: String(props.projectId) } : {},
  })
}

// 选区变化后旧结果不再对应当前文本，直接清空，避免误读
watch(
  () => props.selectedText,
  () => {
    clear()
  },
)

watch(agentRunning, (value) => {
  if (!value && agentRunId.value !== null) {
    void syncAgentConversation()
  }
})

defineExpose({ run, saveAsKnowledge, askSelection, clear })
</script>

<template>
  <section class="ai-panel">
    <header class="ai-header">
      <h3 class="ai-title">AI 助手</h3>
      <el-button v-if="answer || errorMessage" link size="small" @click="clear">清空</el-button>
    </header>

    <div class="ai-selection">
      <p class="ai-section-label">当前选中</p>
      <p v-if="hasSelection" class="ai-quote">{{ selectedText }}</p>
      <p v-else class="ai-hint">在左侧 PDF 中拖选文本，出现浮动工具条后可解释、总结、翻译或高亮</p>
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

    <div class="ask-row">
      <el-input
        v-model="askQuestion"
        size="small"
        placeholder="针对选中文本继续追问"
        :disabled="!hasSelection || loading"
        @keyup.enter="run('ASK', askQuestion)"
      />
      <el-button
        size="small"
        :disabled="!hasSelection || loading || !askQuestion.trim()"
        @click="run('ASK', askQuestion)"
      >
        追问
      </el-button>
    </div>
    <p v-if="hasSelection && !canSave" class="ai-hint">
      当前文献未关联项目，暂不能保存为知识
    </p>

    <div class="agent-ask">
      <p class="ai-section-label">选区提问（Agent）</p>
      <div class="ask-row">
        <el-input
          v-model="agentQuestion"
          size="small"
          placeholder="例如：这段方法的核心贡献是什么？"
          :disabled="!hasSelection || agentRunning"
          @keyup.enter="askSelection"
        />
        <el-button
          size="small"
          type="primary"
          :data-feature="AGENT_FEATURES.selectionAsk"
          :loading="agentSubmitting || agentRunning"
          :disabled="!canAskAgent || !agentQuestion.trim()"
          @click="askSelection"
        >
          选区提问
        </el-button>
      </div>
      <p v-if="projectId <= 0" class="ai-hint">当前文献未关联项目，无法发起选区提问</p>
      <div v-else-if="agentRunId !== null" class="agent-result">
        <p v-if="agentRunning && !agentContent" class="ai-hint">{{ agentStageText }}</p>
        <p v-if="agentContent" class="ai-answer">{{ agentContent }}</p>
        <div v-if="agentCitations.length > 0" class="agent-citations">
          <button
            v-for="citation in agentCitations"
            :key="citation.id"
            type="button"
            class="agent-citation"
            @click="jumpToCitation(citation.pageNumber)"
          >
            {{ citation.paperTitle || `文献 #${citation.paperId}` }} · 第 {{ citation.pageNumber }} 页
          </button>
        </div>
        <p v-if="agentError" class="ai-error">{{ agentError }}</p>
        <el-button
          v-if="agentConversationId !== null"
          link
          type="primary"
          size="small"
          @click="openConversation"
        >
          在对话中继续
        </el-button>
      </div>
    </div>

    <div class="agent-summary">
      <div class="summary-head">
        <p class="ai-section-label">全文总结（后台任务）</p>
        <el-button
          size="small"
          :data-feature="AGENT_FEATURES.summarize"
          :loading="summarySubmitting || summaryPolling"
          :disabled="projectId <= 0 || summarySubmitting || summaryPolling"
          @click="summarizePaper"
        >
          总结全文
        </el-button>
      </div>
      <p class="ai-hint">覆盖研究问题、方法与结果等结构，完成后发送站内通知。</p>
      <p v-if="projectId <= 0" class="ai-hint">当前文献未关联项目，无法发起总结</p>
      <p v-else-if="summaryPolling" class="ai-hint">后台任务执行中（每 2 秒刷新），可继续阅读。</p>
      <p v-if="summaryErrorMessage" class="ai-error">{{ summaryErrorMessage }}</p>
      <el-button v-if="summaryReady" link type="primary" size="small" @click="openSummary">
        查看结构化摘要
      </el-button>
    </div>

    <div class="artifact-actions">
      <p class="ai-section-label">文档产物</p>
      <div class="ask-row">
        <el-button
          size="small"
          :data-feature="AGENT_FEATURES.translate"
          :disabled="projectId <= 0"
          @click="openArtifacts('translation')"
        >
          全文翻译
        </el-button>
        <el-button
          size="small"
          :data-feature="AGENT_FEATURES.collectLinks"
          :disabled="projectId <= 0"
          @click="openArtifacts('links')"
        >
          收集链接
        </el-button>
      </div>
      <p v-if="projectId <= 0" class="ai-hint">当前文献未关联项目，无法使用文档产物</p>
    </div>

    <PaperArtifactsDialog
      v-model="artifactsVisible"
      :project-id="projectId"
      :paper-id="paperId"
      :initial-tab="artifactsTab"
    />

    <div class="ai-result">
      <StateWrapper
        :loading="loading"
        :error="errorMessage"
        :empty="!answer"
        @retry="run(lastAction, lastQuestion)"
      >
        <template #loading>
          <LoadingSkeleton :rows="4" />
        </template>
        <template #error>
          <ErrorState :message="errorMessage" @retry="run(lastAction, lastQuestion)" />
        </template>
        <template #empty>
          <EmptyState
            title="暂无 AI 结果"
            description="选中文本后点击解释 / 总结 / 翻译，结果会显示在这里"
          />
        </template>
        <p class="ai-answer">{{ answer }}</p>
      </StateWrapper>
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

.ask-row {
  display: flex;
  gap: var(--space-2);
}

.agent-ask {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-3);
  border-top: 1px dashed var(--color-border);
}

.agent-result {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  max-height: 260px;
  overflow: auto;
}

.agent-citations {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.agent-summary {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-3);
  border-top: 1px dashed var(--color-border);
}

.summary-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.artifact-actions {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-3);
  border-top: 1px dashed var(--color-border);
}

.agent-citation {
  padding: 1px var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-primary);
  cursor: pointer;
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.agent-citation:hover {
  border-color: var(--color-primary);
}

.ai-error {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-danger);
}

.ai-result {
  flex: 1;
  min-height: 0;
  overflow: auto;
}

.ai-answer {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
  white-space: pre-wrap;
}
</style>
