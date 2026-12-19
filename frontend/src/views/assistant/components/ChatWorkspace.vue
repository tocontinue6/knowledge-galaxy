<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { storeToRefs } from 'pinia'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchProjects } from '@/api/project'
import {
  createConversation,
  deleteConversation,
  fetchConversation,
  fetchConversationCategories,
  fetchConversations,
  fetchMessages,
  lockConversationModel,
  regenerateMessage,
  saveAnswerAsKnowledge,
  sendMessage,
  updateConversation,
  type ConversationQuery,
} from '@/api/conversation'
import { cancelAgentRun, confirmAgentRun, fetchAgentRun } from '@/api/agent'
import {
  cancelAnswerFeedback,
  fetchConversationFeedback,
  submitAnswerFeedback,
} from '@/api/feedback'
import {
  clearDefaultModelProfile,
  setDefaultModelProfile,
  testModelProfile,
} from '@/api/modelProfile'
import { isApiError } from '@/request/error'
import { estimateChatUsage } from '@/api/usage'
import type { UsageEstimateResult } from '@/types/usage'
import { useChatRun } from '@/composables/useChatRun'
import { useModelStore } from '@/stores/model'
import { AGENT_FEATURES } from '@/config/features'
import type {
  AgentRunDetail,
  AgentPlanView,
  ChatMessage,
  CitationItem,
  ClaimItem,
  ConversationItem,
  EvidenceSummary,
  GlossaryHit,
  GraphRelationEvidence,
  ToolCallView,
} from '@/types/assistant'
import type { FeedbackRating } from '@/types/feedback'
import type { ModelProfile } from '@/types/modelProfile'
import ModelPicker from '@/components/model/ModelPicker.vue'
import ModelProfileDialog from '@/components/model/ModelProfileDialog.vue'
import type { Project } from '@/types/project'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import MessageBubble from './MessageBubble.vue'
import CitationPanel from './CitationPanel.vue'
import AgentTracePanel from './AgentTracePanel.vue'
import GlossaryPanel from './GlossaryPanel.vue'
import GraphEvidencePanel from './GraphEvidencePanel.vue'

interface Props {
  /** 项目工作台传入；为空表示全局助手 */
  projectId?: number
  /** 路由中的会话编号 */
  conversationId?: number
}

const props = defineProps<Props>()

const emit = defineEmits<{
  'select-conversation': [id: number]
}>()

const router = useRouter()
const chatRun = useChatRun()

const conversations = ref<ConversationItem[]>([])
const messages = ref<ChatMessage[]>([])
const activeId = ref<number | null>(props.conversationId ?? null)
const activeTitle = ref<string | null>(null)
const currentRun = ref<AgentRunDetail | null>(null)
/** 当前打开的会话（含锁定模型与有效默认） */
const activeConversation = computed(
  () => conversations.value.find((item) => item.id === activeId.value) ?? null,
)
/** 会话锁定模型弹窗 */
const lockDialogVisible = ref(false)
const lockTarget = ref<ConversationItem | null>(null)
const lockSelection = ref(0)
const lockSaving = ref(false)
/** 当前会话已评价消息：messageId -> GOOD/BAD */
const feedbackMap = ref<Record<number, FeedbackRating>>({})
const loadingList = ref(false)
const loadingMessages = ref(false)
const sending = ref(false)
const stopping = ref(false)
const confirming = ref(false)
const errorMessage = ref('')
const input = ref('')
const sideTab = ref<'citations' | 'evidence' | 'agent' | 'glossary'>('citations')
const chatBody = ref<HTMLElement | null>(null)
/** 生成开始 30s 仍未出首字时提示响应较慢，出字或结束后清除 */
const slowResponse = ref(false)
let slowTimer: number | undefined
/** 本次提问的预计消耗：输入或模型变化后防抖查询 */
const usageEstimate = ref<UsageEstimateResult | null>(null)
let estimateTimer: number | undefined

/** 模型状态统一由 Pinia store 维护：0 表示平台默认，其余为用户 BYOK 档案 */
const modelStore = useModelStore()
const {
  profiles: modelProfiles,
  loading: loadingProfiles,
  selectedProfileId,
  demoMode,
  catalog: modelCatalog,
  modelStatus,
  error: modelStoreError,
} = storeToRefs(modelStore)
/** 模型快速添加/编辑弹窗：与 AI 设置页共用同一表单组件 */
const profileDialogVisible = ref(false)
const editingProfile = ref<ModelProfile | null>(null)

/** 会话面板筛选条件，全部由服务端过滤与排序 */
const keyword = ref('')
const favoriteOnly = ref(false)
const categoryFilter = ref<string | null>(null)
const categories = ref<string[]>([])
let keywordTimer: number | undefined

const projects = ref<Project[]>([])
const loadingProjects = ref(false)
const creating = ref(false)
/** 当前对话所属项目：全局助手由用户选择，项目工作台传入时固定 */
const selectedProjectId = ref<number | null>(props.projectId ?? null)

const running = computed(() => chatRun.running.value)
const stageLabel = computed(() => chatRun.stage.value)
const waitingRunId = computed(() => {
  if (currentRun.value && currentRun.value.status === 'WAITING_USER_CONFIRMATION') {
    return currentRun.value.runId
  }
  return null
})
const lastAssistantId = computed(() => {
  const assistant = [...messages.value].reverse().find((item) => item.role === 'ASSISTANT')
  return assistant?.id ?? null
})
const latestAssistant = computed(
  () => [...messages.value].reverse().find((item) => item.role === 'ASSISTANT') ?? null,
)
const sideCitations = computed(() =>
  latestAssistant.value ? displayCitations(latestAssistant.value) : [],
)
/** 术语表按当前选择项目隔离 */
const glossaryProjectId = computed<number | null>(() => selectedProjectId.value)
/** 本次回答被重述的术语：流式中用事件数据，结束后用运行详情 */
const restatedHits = computed<GlossaryHit[]>(() => {
  if (running.value && chatRun.glossaryHits.value.length > 0) {
    return chatRun.glossaryHits.value
  }
  return currentRun.value?.glossaryHits ?? []
})
/** 工具计划：流式中用事件数据，结束后用运行详情 */
const planView = computed<AgentPlanView | null>(
  () => chatRun.plan.value ?? currentRun.value?.plan ?? null,
)
/** 证据融合摘要：流式中用事件数据，结束后用运行详情 */
const evidenceView = computed<EvidenceSummary | null>(
  () => chatRun.evidence.value ?? currentRun.value?.evidence ?? null,
)
/** 结论依据：服务端已降级的断言优先 */
const claimsView = computed<ClaimItem[]>(() => {
  if (chatRun.claims.value.length > 0) {
    return chatRun.claims.value
  }
  return currentRun.value?.claims ?? []
})
const evidenceCount = computed<number>(() => {
  const item = evidenceView.value
  return item
    ? item.chunkCount + item.knowledgeCount + item.relationCount + item.relationEvidenceCount
    : 0
})
const traceTools = computed<ToolCallView[]>(() => {
  if (chatRun.runId.value !== null && chatRun.toolCalls.value.length > 0) {
    return chatRun.toolCalls.value
  }
  return (currentRun.value?.toolCalls ?? []).map((call) => ({
    toolCallId: String(call.id),
    toolName: call.toolName,
    status: normalizeToolStatus(call.status),
    durationMs: call.durationMs,
  }))
})
const traceStatus = computed(() => {
  if (running.value) {
    return 'RUNNING'
  }
  return currentRun.value?.status ?? ''
})
const traceStage = computed(() => {
  if (running.value) {
    return stageLabel.value
  }
  return currentRun.value?.currentStage ?? ''
})
/** 已选项目且输入非空即可发送；无会话时发送会自动创建会话 */
const canSend = computed(
  () =>
    selectedProjectId.value !== null &&
    input.value.trim().length > 0 &&
    !sending.value &&
    !running.value,
)
/** 本次运行耗时（秒，保留一位小数），用于用量徽章 */
const runDurationSeconds = computed<number | null>(() => {
  const start = currentRun.value?.startedAt
  const end = currentRun.value?.endedAt
  if (!start || !end) {
    return null
  }
  const ms = Date.parse(end) - Date.parse(start)
  if (!Number.isFinite(ms) || ms < 0) {
    return null
  }
  return Math.round(ms / 100) / 10
})
const usageText = computed(() => {
  const usage = currentRun.value?.usage
  if (!usage) {
    return ''
  }
  const parts: string[] = []
  if (usage.modelName) {
    parts.push(usage.modelName)
  }
  if (runDurationSeconds.value !== null) {
    parts.push(`${runDurationSeconds.value}s`)
  }
  const total = (usage.promptTokens ?? 0) + (usage.completionTokens ?? 0)
  const yuan = ((usage.costMicros ?? 0) / 1_000_000).toFixed(4)
  const source = usage.billSource === 'BYOK' ? 'BYOK' : '平台额度'
  parts.push(`${total} tokens`, `¥${yuan}`, source)
  if (usage.fallback) {
    parts.push('已自动回退到平台模型')
  }
  return parts.join(' · ')
})
/** 当前运行的可读错误与建议，用于失败回答气泡 */
const runErrorText = computed(() => {
  if (!chatRun.errorMessage.value) {
    return ''
  }
  const suggestion = chatRun.errorSuggestion.value
  return suggestion
    ? `${chatRun.errorMessage.value}；建议：${suggestion}`
    : chatRun.errorMessage.value
})
/** 预计消耗：复用后端预估接口，展示 tokens、费用、计费来源与倍率 */
const estimateText = computed(() => {
  const estimate = usageEstimate.value
  if (!estimate || !input.value.trim()) {
    return ''
  }
  const yuan = (estimate.estimatedCostMicros / 1_000_000).toFixed(4)
  const parts = [`预计 ${estimate.estimatedTotalTokens} tokens`, `¥${yuan}`]
  parts.push(estimate.billSource === 'BYOK' ? 'BYOK 不计平台额度' : '平台额度')
  if (estimate.free) {
    parts.push('限时免费')
  } else if (estimate.multiplierBp !== 10_000) {
    parts.push(`倍率 ${estimate.multiplierBp / 10_000}x`)
  }
  return parts.join(' · ')
})

function normalizeToolStatus(status: string): ToolCallView['status'] {
  if (status === 'RUNNING' || status === 'FAILED' || status === 'WAITING_CONFIRMATION') {
    return status
  }
  return 'COMPLETED'
}

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function formatTime(value: string | null): string {
  return value ? value.replace('T', ' ').slice(5, 16) : ''
}

function displayContent(message: ChatMessage): string {
  if (running.value && message.agentRunId !== null && message.agentRunId === chatRun.runId.value) {
    return chatRun.content.value || message.content
  }
  return message.content
}

function displayCitations(message: ChatMessage): CitationItem[] {
  if (running.value && message.agentRunId !== null && message.agentRunId === chatRun.runId.value
    && chatRun.citations.value.length > 0) {
    return chatRun.citations.value
  }
  return message.citations
}

function isStreaming(message: ChatMessage): boolean {
  return running.value && message.agentRunId !== null && message.agentRunId === chatRun.runId.value
}

/** 失败回答只展示当前运行的可读原因，历史失败不强行回填 */
function failureText(message: ChatMessage): string {
  if (message.status !== 'FAILED' || message.agentRunId === null) {
    return ''
  }
  return message.agentRunId === chatRun.runId.value ? runErrorText.value : ''
}

/** 列表查询条件：搜索/收藏/分类都交给服务端，前端只透传 */
function conversationQuery(): ConversationQuery {
  return {
    projectId: selectedProjectId.value ?? undefined,
    keyword: keyword.value.trim() || undefined,
    favoriteOnly: favoriteOnly.value || undefined,
    category: categoryFilter.value ?? undefined,
    pageNum: 1,
    pageSize: 50,
  }
}

function applyConversations(records: ConversationItem[]): void {
  conversations.value = records
  const current = records.find((item) => item.id === activeId.value)
  if (current) {
    activeTitle.value = current.title
  }
}

async function loadConversations(): Promise<void> {
  loadingList.value = true
  try {
    const result = await fetchConversations(conversationQuery())
    applyConversations(result.records)
  } catch (error) {
    errorMessage.value = messageOf(error, '会话列表加载失败，请稍后重试')
  } finally {
    loadingList.value = false
  }
}

async function loadConversationsQuiet(): Promise<void> {
  try {
    const result = await fetchConversations(conversationQuery())
    applyConversations(result.records)
  } catch {
    // 列表刷新失败不影响当前对话
  }
}

async function loadCategories(): Promise<void> {
  try {
    categories.value = await fetchConversationCategories()
    if (categoryFilter.value !== null && !categories.value.includes(categoryFilter.value)) {
      categoryFilter.value = null
    }
  } catch {
    categories.value = []
  }
}

/** 会话设置变更后统一刷新列表与分类，当前选中保持不变，避免列表闪烁 */
async function refreshConversationList(): Promise<void> {
  await loadConversationsQuiet()
  await loadCategories()
}

async function selectConversation(conversationId: number): Promise<void> {
  if (activeId.value === conversationId) {
    return
  }
  const target = conversations.value.find((item) => item.id === conversationId)
  activeTitle.value = target?.title ?? null
  selectedProfileId.value = target?.effectiveModelProfileId ?? 0
  chatRun.reset()
  feedbackMap.value = {}
  activeId.value = conversationId
  emit('select-conversation', conversationId)
  await loadMessages(conversationId)
}

async function loadMessages(conversationId: number): Promise<void> {
  loadingMessages.value = true
  errorMessage.value = ''
  // 会话切换/刷新后，输入区选择与后端解析的有效默认保持一致
  const conversation = conversations.value.find((item) => item.id === conversationId)
  if (conversation) {
    selectedProfileId.value = conversation.effectiveModelProfileId ?? 0
  }
  try {
    const result = await fetchMessages(conversationId)
    messages.value = result.records
    void loadConversationFeedback(conversationId)
    const lastAssistant = [...result.records]
      .reverse()
      .find((item) => item.role === 'ASSISTANT' && item.agentRunId !== null)
    if (!lastAssistant || lastAssistant.agentRunId === null) {
      currentRun.value = null
      chatRun.reset()
      return
    }
    const detail = await fetchAgentRun(lastAssistant.agentRunId)
    currentRun.value = detail
    if (detail.status === 'PENDING' || detail.status === 'RUNNING') {
      chatRun.start(detail.runId)
    } else {
      chatRun.hydrate(detail)
    }
    scrollToBottom()
  } catch (error) {
    messages.value = []
    errorMessage.value = messageOf(error, '消息加载失败，请稍后重试')
  } finally {
    loadingMessages.value = false
  }
}

async function refreshRunState(): Promise<void> {
  if (activeId.value === null) {
    return
  }
  await loadMessages(activeId.value)
  await loadConversationsQuiet()
}

/** 加载当前用户对会话内回答的评价，失败的旧状态不阻断消息展示 */
async function loadConversationFeedback(conversationId: number): Promise<void> {
  try {
    const rows = await fetchConversationFeedback(conversationId)
    const map: Record<number, FeedbackRating> = {}
    rows.forEach((row) => {
      map[row.messageId] = row.rating
    })
    feedbackMap.value = map
  } catch {
    feedbackMap.value = {}
  }
}

/** 点赞/点踩：再次点击同一评价即取消 */
async function handleFeedback(message: ChatMessage, rating: FeedbackRating): Promise<void> {
  try {
    if (feedbackMap.value[message.id] === rating) {
      await cancelAnswerFeedback(message.id)
      const next = { ...feedbackMap.value }
      delete next[message.id]
      feedbackMap.value = next
      ElMessage.success('已取消评价')
      return
    }
    await submitAnswerFeedback(message.id, rating)
    feedbackMap.value = { ...feedbackMap.value, [message.id]: rating }
    ElMessage.success(rating === 'GOOD' ? '已标记为有帮助' : '已标记为需改进')
  } catch (error) {
    ElMessage.error(messageOf(error, '评价提交失败，请稍后重试'))
  }
}

async function handleSend(): Promise<void> {
  if (!canSend.value) {
    return
  }
  const content = input.value.trim()
  input.value = ''
  sending.value = true
  errorMessage.value = ''
  try {
    // 尚未选中会话时先自动创建，用户无需手动新建话题
    const conversationId = activeId.value ?? (await ensureConversation(content))
    await sendMessage(conversationId, content, selectedProfileId.value || null)
    await loadMessages(conversationId)
    await loadConversationsQuiet()
  } catch (error) {
    input.value = content
    errorMessage.value = messageOf(error, '发送失败，请稍后重试')
  } finally {
    sending.value = false
  }
}

/** 模型档案由 store 统一加载：默认选中账号默认模型，选择失效时自动回落 */
async function loadModelProfiles(): Promise<void> {
  await modelStore.refresh()
}

/** 演示模式切换：后端记录为手动设置，开启后所有调用强制离线 */
async function handleDemoModeChange(enabled: boolean): Promise<void> {
  try {
    const preference = await modelStore.toggleDemoMode(enabled)
    ElMessage.success(
      preference.demoMode ? '已开启离线演示，不调用真实模型' : '已切换为真实调用',
    )
  } catch (error) {
    ElMessage.error(messageOf(error, '演示模式切换失败，请稍后重试'))
  }
}

function handleProfileChange(): void {
  ElMessage.info('已切换，下一次提问生效（历史上下文将重发）')
}

/** 模型面板选中：会话锁定后切换会同步更新锁定；未锁定时仅影响下一次提问 */
async function selectProfile(id: number): Promise<void> {
  if (id === selectedProfileId.value) {
    return
  }
  const conversation = activeConversation.value
  if (conversation && conversation.modelProfileId !== null) {
    try {
      await ElMessageBox.confirm(
        '该会话已锁定模型，切换将同步更新会话锁定，后续提问都使用新模型。',
        '更新会话锁定',
        { type: 'warning', confirmButtonText: '更新锁定', cancelButtonText: '取消' },
      )
    } catch {
      return
    }
    const previous = selectedProfileId.value
    try {
      const updated = await lockConversationModel(conversation.id, id === 0 ? null : id)
      applyConversationModel(updated)
      selectedProfileId.value = updated.effectiveModelProfileId ?? 0
      ElMessage.success(id === 0 ? '已解除会话锁定，后续使用默认模型' : '会话模型已更新并锁定')
    } catch (error) {
      selectedProfileId.value = previous
      ElMessage.error(messageOf(error, '更新会话锁定失败，请稍后重试'))
    }
    return
  }
  if (running.value) {
    try {
      await ElMessageBox.confirm(
        '当前回答仍在生成，切换模型只影响下一次提问，是否继续切换？',
        '切换模型',
        { type: 'warning', confirmButtonText: '切换', cancelButtonText: '取消' },
      )
    } catch {
      return
    }
  }
  selectedProfileId.value = id
  handleProfileChange()
}

/** 会话锁定变更后同步列表项，保持标签与有效默认一致 */
function applyConversationModel(updated: ConversationItem): void {
  conversations.value = conversations.value.map((item) =>
    item.id === updated.id
      ? {
          ...item,
          modelProfileId: updated.modelProfileId,
          effectiveModelProfileId: updated.effectiveModelProfileId,
        }
      : item,
  )
}

function openLockDialog(conversation: ConversationItem): void {
  lockTarget.value = conversation
  lockSelection.value = conversation.modelProfileId ?? 0
  lockDialogVisible.value = true
}

/** 锁定弹窗：0 表示解除锁定，其余表示锁定到该档案 */
async function handleLockModel(): Promise<void> {
  const target = lockTarget.value
  if (!target) {
    return
  }
  lockSaving.value = true
  const previous = selectedProfileId.value
  try {
    const updated = await lockConversationModel(
      target.id,
      lockSelection.value === 0 ? null : lockSelection.value,
    )
    applyConversationModel(updated)
    if (updated.id === activeId.value) {
      selectedProfileId.value = updated.effectiveModelProfileId ?? 0
    }
    ElMessage.success(lockSelection.value === 0 ? '已解除会话锁定' : '会话模型已锁定')
    lockDialogVisible.value = false
  } catch (error) {
    selectedProfileId.value = previous
    ElMessage.error(messageOf(error, '锁定失败，请稍后重试'))
  } finally {
    lockSaving.value = false
  }
}

/** 打开新增模型弹窗，确保不会复用上一次编辑对象 */
function openProfileAdd(): void {
  editingProfile.value = null
  profileDialogVisible.value = true
}

/** 在模型面板中直接编辑某条档案 */
function handleProfileEdit(profile: ModelProfile): void {
  editingProfile.value = profile
  profileDialogVisible.value = true
}

/** 模型面板快捷测试：成功后刷新健康状态 */
async function handleProfileTest(profile: ModelProfile): Promise<void> {
  try {
    const result = await testModelProfile(profile.id)
    if (result.demoModeDisabled) {
      await modelStore.loadPreference()
    }
    ElMessage.success(`连通成功：${result.modelName}，${result.latencyMs}ms`)
    await modelStore.refresh()
  } catch (error) {
    ElMessage.error(messageOf(error, '连通性测试失败'))
  }
}

/** 新模型添加成功后刷新列表并立即切换到该模型 */
async function handleProfileSaved(saved: ModelProfile): Promise<void> {
  editingProfile.value = null
  await loadModelProfiles()
  selectedProfileId.value = saved.id
  handleProfileChange()
}

/** 账号级默认模型：设为默认后新会话自动使用；id=0 表示恢复平台默认 */
async function handleSetDefaultModel(id: number): Promise<void> {
  try {
    if (id === 0) {
      await clearDefaultModelProfile()
      ElMessage.success('已恢复平台默认模型')
    } else {
      await setDefaultModelProfile(id)
      ElMessage.success('已设为默认模型，新会话将自动使用')
    }
    await loadModelProfiles()
    // 恢复平台默认时当前选择同步回到平台，避免刷新后仍停留在旧档案
    modelStore.select(id)
  } catch (error) {
    ElMessage.error(messageOf(error, '默认模型设置失败，请稍后重试'))
  }
}

async function handleStop(): Promise<void> {
  const runId = chatRun.runId.value
  if (runId === null) {
    chatRun.stop()
    return
  }
  stopping.value = true
  const wasRunning = running.value
  try {
    await cancelAgentRun(runId)
    ElMessage.info('已停止生成')
  } catch (error) {
    ElMessage.error(messageOf(error, '停止生成失败'))
  } finally {
    stopping.value = false
  }
  chatRun.stop()
  // running 由 true 变 false 时 watcher 会刷新；等待确认场景本来就不是 running，需要手动刷新
  if (!wasRunning) {
    await refreshRunState()
  }
}

async function handleRegenerate(message: ChatMessage): Promise<void> {
  if (activeId.value === null) {
    return
  }
  try {
    await regenerateMessage(message.id)
    await loadMessages(activeId.value)
    await loadConversationsQuiet()
  } catch (error) {
    ElMessage.error(messageOf(error, '重新生成失败'))
  }
}

async function handleSave(message: ChatMessage): Promise<void> {
  try {
    await saveAnswerAsKnowledge(message.id)
    ElMessage.success('已保存为待审核知识，可在知识库中审核')
  } catch (error) {
    ElMessage.error(messageOf(error, '保存为知识失败'))
  }
}

async function handleConfirm(): Promise<void> {
  if (!currentRun.value) {
    return
  }
  confirming.value = true
  try {
    const result = await confirmAgentRun(currentRun.value.runId)
    ElMessage.success(result.knowledgeId ? '已保存为待审核知识' : '已确认')
    await refreshRunState()
  } catch (error) {
    ElMessage.error(messageOf(error, '确认失败，请稍后重试'))
  } finally {
    confirming.value = false
  }
}

function handleJump(citation: CitationItem): void {
  if (citation.evidenceType === 'RELATION') {
    const relation = evidenceView.value?.relations.find(
      (item) => item.relationId === citation.relationId,
    )
    const paperId = relation?.paperId ?? citation.paperId ?? 0
    if (paperId > 0) {
      void router.push({
        name: 'knowledge-graph',
        query: {
          paperId: String(paperId),
          ...(currentRun.value?.projectId
            ? { projectId: String(currentRun.value.projectId) }
            : {}),
        },
      })
      return
    }
    ElMessage.info('该关系暂无可定位的论文')
    return
  }
  if (citation.paperId && citation.paragraphIndex) {
    void router.push({
      name: 'literature-read',
      params: { paperId: citation.paperId },
      query: {
        paragraph: String(citation.paragraphIndex),
        ...(currentRun.value?.projectId
          ? { projectId: String(currentRun.value.projectId) }
          : {}),
      },
    })
    return
  }
  if (citation.paperId && citation.pageNumber) {
    void router.push({
      name: 'literature-read',
      params: { paperId: citation.paperId },
      query: { page: String(citation.pageNumber) },
    })
  }
}

/** 图谱证据卡片跳转：打开该关系来源论文的单篇知识图谱工作区 */
function handleEvidenceOpen(relation: GraphRelationEvidence): void {
  if (!relation.paperId) {
    ElMessage.info('该关系暂无可定位的论文')
    return
  }
  void router.push({
    name: 'knowledge-graph',
    query: {
      paperId: String(relation.paperId),
      ...(currentRun.value?.projectId
        ? { projectId: String(currentRun.value.projectId) }
        : {}),
    },
  })
}

/** 全局助手加载可选项目，并优先定位路由会话所属项目 */
async function initProjectScope(): Promise<void> {
  if (props.projectId !== undefined) {
    selectedProjectId.value = props.projectId
    return
  }
  loadingProjects.value = true
  try {
    const result = await fetchProjects({ pageNum: 1, pageSize: 100 })
    projects.value = result.records
  } catch {
    projects.value = []
  } finally {
    loadingProjects.value = false
  }
  if (props.conversationId !== undefined) {
    try {
      const conversation = await fetchConversation(props.conversationId)
      activeTitle.value = conversation.title
      selectedProjectId.value = conversation.projectId ?? projects.value[0]?.id ?? null
      return
    } catch {
      // 会话不存在或无权访问时回落默认项目
    }
  }
  selectedProjectId.value = projects.value[0]?.id ?? null
}

/** 切换项目：清空当前对话并展开该项目最近会话 */
async function handleProjectChange(): Promise<void> {
  activeId.value = null
  activeTitle.value = null
  messages.value = []
  currentRun.value = null
  feedbackMap.value = {}
  chatRun.reset()
  await loadConversations()
  if (conversations.value.length > 0) {
    await selectConversation(conversations.value[0].id)
    return
  }
  if (props.projectId === undefined) {
    void router.push({ name: 'assistant' })
  }
}

/** 一键开启新对话：不再弹窗填写项目与标题 */
async function handleCreate(): Promise<void> {
  const projectId = selectedProjectId.value
  if (projectId === null) {
    ElMessage.warning('请先选择项目，AI 才能检索项目资料')
    return
  }
  creating.value = true
  try {
    const conversation = await createConversation({ projectId })
    chatRun.reset()
    messages.value = []
    currentRun.value = null
    feedbackMap.value = {}
    activeId.value = conversation.id
    activeTitle.value = conversation.title
    selectedProfileId.value = conversation.effectiveModelProfileId ?? 0
    emit('select-conversation', conversation.id)
    await loadConversationsQuiet()
  } catch (error) {
    ElMessage.error(messageOf(error, '新建对话失败'))
  } finally {
    creating.value = false
  }
}

/** 无会话直接提问时按当前项目自动创建，标题取首条提问便于后续识别 */
async function ensureConversation(firstQuestion: string): Promise<number> {
  const title = firstQuestion.length > 30 ? `${firstQuestion.slice(0, 30)}…` : firstQuestion
  const conversation = await createConversation({
    projectId: selectedProjectId.value,
    title,
  })
  activeId.value = conversation.id
  activeTitle.value = conversation.title
  selectedProfileId.value = conversation.effectiveModelProfileId ?? 0
  emit('select-conversation', conversation.id)
  await loadConversationsQuiet()
  return conversation.id
}

async function handleRenameConversation(conversation: ConversationItem): Promise<void> {
  let title = ''
  try {
    const result = await ElMessageBox.prompt('请输入新的会话标题', '重命名会话', {
      confirmButtonText: '保存',
      cancelButtonText: '取消',
      inputValue: conversation.title ?? '',
      inputValidator: (value: string) => (value && value.trim().length > 0 ? true : '标题不能为空'),
    })
    title = result.value.trim()
  } catch {
    return
  }
  try {
    await updateConversation(conversation.id, { title })
    ElMessage.success('已重命名会话')
    await refreshConversationList()
  } catch (error) {
    ElMessage.error(messageOf(error, '重命名失败'))
  }
}

async function togglePin(conversation: ConversationItem): Promise<void> {
  const pinned = conversation.isPinned !== 1
  try {
    await updateConversation(conversation.id, { pinned })
    ElMessage.success(pinned ? '已置顶会话' : '已取消置顶')
    await refreshConversationList()
  } catch (error) {
    ElMessage.error(messageOf(error, '置顶操作失败'))
  }
}

async function toggleFavorite(conversation: ConversationItem): Promise<void> {
  const favorite = conversation.isFavorite !== 1
  try {
    await updateConversation(conversation.id, { favorite })
    ElMessage.success(favorite ? '已收藏会话' : '已取消收藏')
    await refreshConversationList()
  } catch (error) {
    ElMessage.error(messageOf(error, '收藏操作失败'))
  }
}

async function handleCategoryConversation(conversation: ConversationItem): Promise<void> {
  let category = ''
  try {
    const result = await ElMessageBox.prompt('设置会话分类，留空表示清除分类', '会话分类', {
      confirmButtonText: '保存',
      cancelButtonText: '取消',
      inputValue: conversation.category ?? '',
      inputValidator: (value: string) =>
        !value || value.trim().length <= 64 ? true : '分类不能超过 64 字',
    })
    category = result.value.trim()
  } catch {
    return
  }
  try {
    await updateConversation(conversation.id, { category: category || null })
    ElMessage.success(category ? '会话分类已更新' : '会话分类已清除')
    await refreshConversationList()
    categories.value = await fetchConversationCategories()
  } catch (error) {
    ElMessage.error(messageOf(error, '分类更新失败'))
  }
}

async function handleDelete(conversationId: number): Promise<void> {
  try {
    await ElMessageBox.confirm('删除会话后消息将不可见，且不可恢复。', '删除会话', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await deleteConversation(conversationId)
    if (activeId.value === conversationId) {
      chatRun.reset()
      messages.value = []
      currentRun.value = null
      feedbackMap.value = {}
      activeId.value = null
      activeTitle.value = null
    }
    await refreshConversationList()
    ElMessage.success('已删除会话')
  } catch (error) {
    ElMessage.error(messageOf(error, '删除会话失败'))
  }
}

function handleDeleteActive(): void {
  if (activeId.value !== null) {
    void handleDelete(activeId.value)
  }
}

function handleConversationCommand(conversation: ConversationItem, command: unknown): void {
  if (command === 'rename') {
    void handleRenameConversation(conversation)
  } else if (command === 'pin') {
    void togglePin(conversation)
  } else if (command === 'favorite') {
    void toggleFavorite(conversation)
  } else if (command === 'category') {
    void handleCategoryConversation(conversation)
  } else if (command === 'lock-model') {
    openLockDialog(conversation)
  } else if (command === 'delete') {
    void handleDelete(conversation.id)
  }
}

function scrollToBottom(): void {
  void nextTick(() => {
    if (chatBody.value) {
      chatBody.value.scrollTop = chatBody.value.scrollHeight
    }
  })
}

/** 开始计时：30s 内未收到任何正文则提示响应较慢 */
function startSlowTimer(): void {
  clearSlowTimer()
  slowTimer = window.setTimeout(() => {
    slowResponse.value = true
  }, 30_000)
}

function clearSlowTimer(): void {
  window.clearTimeout(slowTimer)
  slowTimer = undefined
  slowResponse.value = false
}

watch(
  () => chatRun.running.value,
  (value) => {
    if (value) {
      startSlowTimer()
    } else {
      clearSlowTimer()
    }
    if (!value && chatRun.runId.value !== null) {
      void refreshRunState()
    }
  },
)

watch(
  () => chatRun.content.value,
  (value) => {
    if (value) {
      clearSlowTimer()
    }
    scrollToBottom()
  },
)

watch(
  () => props.conversationId,
  (value) => {
    if (value !== undefined && value !== activeId.value) {
      const target = conversations.value.find((item) => item.id === value)
      activeTitle.value = target?.title ?? null
      chatRun.reset()
      feedbackMap.value = {}
      activeId.value = value
      selectedProfileId.value = target?.effectiveModelProfileId ?? 0
      void loadMessages(value)
    }
  },
)

watch(
  () => messages.value.length,
  () => scrollToBottom(),
)

// 标题搜索防抖 300ms，避免逐字请求
watch(keyword, () => {
  window.clearTimeout(keywordTimer)
  keywordTimer = window.setTimeout(() => {
    void loadConversations()
  }, 300)
})

watch([favoriteOnly, categoryFilter], () => {
  void loadConversations()
})

/** 输入或模型变化后防抖查询预计消耗，失败静默降级 */
watch([input, selectedProfileId], () => {
  window.clearTimeout(estimateTimer)
  const text = input.value.trim()
  if (!text || selectedProjectId.value === null) {
    usageEstimate.value = null
    return
  }
  estimateTimer = window.setTimeout(() => {
    void refreshEstimate(text)
  }, 600)
})

async function refreshEstimate(text: string): Promise<void> {
  try {
    usageEstimate.value = await estimateChatUsage(text, selectedProfileId.value || null)
  } catch {
    usageEstimate.value = null
  }
}

onBeforeUnmount(() => {
  window.clearTimeout(keywordTimer)
  window.clearTimeout(estimateTimer)
  clearSlowTimer()
})

onMounted(async () => {
  void loadModelProfiles()
  void modelStore.loadPreference()
  void modelStore.loadCatalog()
  void modelStore.loadModelStatus()
  void loadCategories()
  await initProjectScope()
  await loadConversations()
  if (activeId.value !== null && conversations.value.some((item) => item.id === activeId.value)) {
    await loadMessages(activeId.value)
    return
  }
  // 路由中的会话不可用时回落该项目最近会话；都没有则停在可直接提问的空态
  activeId.value = null
  activeTitle.value = null
  if (conversations.value.length > 0) {
    await selectConversation(conversations.value[0].id)
  }
})
</script>

<template>
  <section class="chat-workspace">
    <aside class="conversation-pane">
      <div class="pane-header">
        <span class="pane-title">会话</span>
        <el-button size="small" type="primary" :loading="creating" @click="handleCreate">
          新对话
        </el-button>
      </div>
      <div class="pane-filters">
        <el-input v-model="keyword" size="small" clearable placeholder="搜索会话标题" />
        <div class="pane-filter-row">
          <button
            type="button"
            class="filter-toggle"
            :class="{ 'is-active': favoriteOnly }"
            @click="favoriteOnly = !favoriteOnly"
          >
            仅收藏
          </button>
          <el-select
            v-model="categoryFilter"
            class="filter-select"
            size="small"
            clearable
            placeholder="全部分类"
          >
            <el-option v-for="item in categories" :key="item" :label="item" :value="item" />
          </el-select>
        </div>
      </div>
      <p v-if="loadingList" class="pane-hint">加载中…</p>
      <p v-else-if="conversations.length === 0" class="pane-hint">
        {{ keyword || favoriteOnly || categoryFilter ? '没有符合条件的会话' : '暂无会话，直接输入问题即可开始' }}
      </p>
      <ul v-else class="conversation-list">
        <li
          v-for="conversation in conversations"
          :key="conversation.id"
          class="conversation-row"
          :class="{ 'is-active': conversation.id === activeId }"
        >
          <button
            type="button"
            class="conversation-item"
            :class="{ 'is-active': conversation.id === activeId }"
            @click="selectConversation(conversation.id)"
          >
            <span class="conversation-line">
              <span class="conversation-title">{{ conversation.title || '未命名会话' }}</span>
              <span
                v-if="conversation.isFavorite === 1"
                class="conversation-star"
                title="已收藏"
              >★</span>
            </span>
            <span class="conversation-meta">
              <span v-if="conversation.category" class="conversation-category">
                {{ conversation.category }}
              </span>
              {{ conversation.messageCount }} 条 · {{ formatTime(conversation.lastMessageAt) }}
            </span>
          </button>
          <span class="conversation-actions" @click.stop>
            <button
              type="button"
              class="conversation-action conversation-pin"
              :class="{ 'is-pinned': conversation.isPinned === 1 }"
              :title="conversation.isPinned === 1 ? '取消置顶' : '置顶会话'"
              @click="togglePin(conversation)"
            >
              <svg viewBox="0 0 24 24" width="13" height="13" aria-hidden="true">
                <path
                  d="M12 17v5M9 10.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V6h1a1 1 0 0 0 0-2H8a1 1 0 0 0 0 2h1z"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.6"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                />
              </svg>
            </button>
            <el-dropdown
              trigger="click"
              placement="bottom-end"
              @command="handleConversationCommand(conversation, $event)"
            >
              <button
                type="button"
                class="conversation-action conversation-more"
                aria-label="更多会话操作"
              >⋯</button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="rename">重命名</el-dropdown-item>
                  <el-dropdown-item command="pin">
                    {{ conversation.isPinned === 1 ? '取消置顶' : '置顶' }}
                  </el-dropdown-item>
                  <el-dropdown-item command="favorite">
                    {{ conversation.isFavorite === 1 ? '取消收藏' : '收藏' }}
                  </el-dropdown-item>
                  <el-dropdown-item command="category">设置分类</el-dropdown-item>
                  <el-dropdown-item command="lock-model">锁定模型</el-dropdown-item>
                  <el-dropdown-item command="delete" divided>删除</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </span>
        </li>
      </ul>
    </aside>

    <main class="chat-pane">
      <header class="chat-header">
        <div>
          <h2 class="chat-title">{{ activeTitle || 'AI 对话' }}</h2>
          <p class="chat-desc">回答仅基于项目内已解析文献与已审核知识，并标注可跳转的证据。</p>
        </div>
        <div class="chat-header-actions">
          <el-tooltip
            v-if="selectedProfileId !== 0"
            content="自有 Key 不扣平台积分，只记录 token 与预估费用"
            placement="bottom"
          >
            <el-tag size="small" type="success">BYOK</el-tag>
          </el-tooltip>
          <span v-if="usageText" class="usage-badge" :data-feature="AGENT_FEATURES.usageBadge">
            {{ usageText }}
          </span>
          <el-button v-if="activeId !== null" size="small" @click="handleDeleteActive">
            删除会话
          </el-button>
        </div>
      </header>

      <el-alert
        v-if="errorMessage"
        class="chat-alert"
        :title="errorMessage"
        type="error"
        :closable="false"
        show-icon
      />

      <div ref="chatBody" class="chat-body">
        <el-empty
          v-if="selectedProjectId === null"
          description="请先选择项目，AI 才能检索项目文献与知识"
          :image-size="72"
        />
        <el-empty
          v-else-if="activeId === null"
          description="输入问题即可开始对话，系统会自动创建会话"
          :image-size="72"
        />
        <div v-else-if="loadingMessages" class="chat-loading">
          <LoadingSkeleton :rows="4" />
        </div>
        <el-empty
          v-else-if="messages.length === 0"
          description="还没有消息，输入问题开始对话"
          :image-size="72"
        />
        <div v-else class="message-list">
          <MessageBubble
            v-for="message in messages"
            :key="message.id"
            :message="message"
            :content="displayContent(message)"
            :citations="displayCitations(message)"
            :glossary-hits="message.id === lastAssistantId ? restatedHits : []"
            :claims="message.id === lastAssistantId ? claimsView : []"
            :error-text="failureText(message)"
            :feedback="feedbackMap[message.id] ?? null"
            :is-last-assistant="message.id === lastAssistantId"
            :streaming="isStreaming(message)"
            :stage-label="stageLabel"
            @regenerate="handleRegenerate"
            @save="handleSave"
            @jump="handleJump"
            @feedback="handleFeedback"
          />
        </div>
      </div>

      <div v-if="waitingRunId !== null" class="confirm-bar">
        <span class="confirm-text">本次回答需要确认后才会保存为待审核知识。</span>
        <div class="confirm-actions">
          <el-button size="small" :disabled="confirming" @click="handleStop">取消</el-button>
          <el-button size="small" type="primary" :loading="confirming" @click="handleConfirm">
            确认保存
          </el-button>
        </div>
      </div>

      <div v-if="slowResponse && running" class="slow-hint">
        <span>响应较慢，可继续等待、点击「停止生成」，或切换模型后重试。</span>
      </div>

      <div class="chat-input">
        <el-input
          v-model="input"
          type="textarea"
          :rows="3"
          maxlength="4000"
          show-word-limit
          resize="none"
          :disabled="selectedProjectId === null || running"
          :placeholder="
            activeId === null
              ? '输入问题开始新的对话，系统会自动创建会话'
              : '输入问题，例如：总结项目文献的核心方法'
          "
          @keydown.enter.exact.prevent="handleSend"
        />
        <div class="input-actions">
          <div class="input-actions-left">
            <ModelPicker
              :model-value="selectedProfileId"
              :profiles="modelProfiles"
              :loading="loadingProfiles"
              :demo-mode="demoMode"
              :catalog="modelCatalog"
              :status="modelStatus"
              :error="modelStoreError"
              @update:model-value="selectProfile"
              @update:demo-mode="handleDemoModeChange"
              @add="openProfileAdd"
              @manage="router.push('/settings/ai')"
              @set-default="handleSetDefaultModel"
              @retry="loadModelProfiles"
              @test="handleProfileTest"
              @edit="handleProfileEdit"
            />
            <el-select
              v-if="projectId === undefined"
              v-model="selectedProjectId"
              class="project-select"
              size="small"
              filterable
              :loading="loadingProjects"
              placeholder="选择项目"
              @change="handleProjectChange"
            >
              <el-option
                v-for="project in projects"
                :key="project.id"
                :label="project.name"
                :value="project.id"
              />
            </el-select>
            <span class="input-hint">Enter 发送，Shift + Enter 换行</span>
            <span
              v-if="estimateText"
              class="estimate-hint"
              :data-feature="AGENT_FEATURES.usageBill"
            >
              {{ estimateText }}
            </span>
          </div>
          <el-button
            v-if="running"
            type="danger"
            plain
            :loading="stopping"
            @click="handleStop"
          >
            停止生成
          </el-button>
          <el-button v-else type="primary" :loading="sending" :disabled="!canSend" @click="handleSend">
            发送
          </el-button>
        </div>
      </div>
    </main>

    <aside class="side-pane">
      <div class="side-tabs">
        <button
          type="button"
          class="side-tab"
          :class="{ 'is-active': sideTab === 'citations' }"
          @click="sideTab = 'citations'"
        >
          引用 {{ sideCitations.length }}
        </button>
        <button
          type="button"
          class="side-tab"
          :class="{ 'is-active': sideTab === 'evidence' }"
          data-feature="agent.graph-evidence"
          @click="sideTab = 'evidence'"
        >
          证据 {{ evidenceCount }}
        </button>
        <button
          type="button"
          class="side-tab"
          :class="{ 'is-active': sideTab === 'agent' }"
          @click="sideTab = 'agent'"
        >
          Agent
        </button>
        <button
          type="button"
          class="side-tab"
          :class="{ 'is-active': sideTab === 'glossary' }"
          @click="sideTab = 'glossary'"
        >
          术语
        </button>
      </div>
      <div class="side-content">
        <CitationPanel
          v-if="sideTab === 'citations'"
          :citations="sideCitations"
          @jump="handleJump"
        />
        <AgentTracePanel
          v-else-if="sideTab === 'agent'"
          :status="traceStatus"
          :stage="traceStage"
          :tools="traceTools"
          :planner="planView?.planner ?? ''"
          :degraded="planView?.degraded ?? false"
          :steps="planView?.steps ?? []"
        />
        <GraphEvidencePanel
          v-else-if="sideTab === 'evidence'"
          :evidence="evidenceView"
          @open="handleEvidenceOpen"
        />
        <GlossaryPanel
          v-else
          :project-id="glossaryProjectId"
          :restated="restatedHits"
        />
      </div>
    </aside>

    <el-dialog v-model="lockDialogVisible" title="会话锁定模型" width="440px">
      <p class="lock-desc">
        锁定后该会话的所有提问都使用所选模型；输入区切换会二次确认并同步更新锁定。
      </p>
      <el-select v-model="lockSelection" class="lock-select" placeholder="选择模型">
        <el-option :value="0" label="平台默认（解除锁定）" />
        <el-option
          v-for="profile in modelProfiles.filter((item) => item.status === 'ACTIVE')"
          :key="profile.id"
          :value="profile.id"
          :label="`${profile.name} · ${profile.modelName}`"
        />
      </el-select>
      <template #footer>
        <el-button @click="lockDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="lockSaving" @click="handleLockModel">保存</el-button>
      </template>
    </el-dialog>

    <ModelProfileDialog
      v-model="profileDialogVisible"
      :profile="editingProfile"
      @saved="handleProfileSaved"
    />
  </section>
</template>

<style scoped>
.chat-workspace {
  display: grid;
  grid-template-columns: 240px minmax(0, 1fr) 300px;
  height: calc(100vh - var(--layout-header-height) - var(--space-6) * 2);
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.conversation-pane {
  display: flex;
  flex-direction: column;
  min-height: 0;
  border-right: 1px solid var(--color-border);
}

.project-select {
  flex: none;
  width: 160px;
}

.pane-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.pane-title {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.pane-hint {
  margin: 0;
  padding: var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.pane-filters {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.pane-filter-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.filter-toggle {
  flex: none;
  height: 24px;
  padding: 0 var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
  transition: color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.filter-toggle:hover {
  color: var(--color-text-primary);
  border-color: var(--color-border-strong);
}

.filter-toggle.is-active {
  color: var(--color-text-inverse);
  background-color: var(--color-bg-ink);
  border-color: var(--color-border-ink);
}

.filter-select {
  flex: 1;
  min-width: 0;
}

.conversation-list {
  flex: 1;
  min-height: 0;
  margin: 0;
  padding: var(--space-2);
  overflow-y: auto;
  list-style: none;
}

.conversation-row {
  position: relative;
}

.conversation-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  width: 100%;
  padding: var(--space-2) 62px var(--space-2) var(--space-2);
  text-align: left;
  cursor: pointer;
  background: none;
  border: 1px solid transparent;
  border-radius: var(--radius-md);
}

.conversation-item:hover {
  background-color: var(--color-bg-page);
}

.conversation-item.is-active {
  background-color: var(--color-bg-page);
  border-color: var(--color-primary);
}

.conversation-line {
  display: flex;
  gap: var(--space-1);
  align-items: center;
  min-width: 0;
}

.conversation-star {
  flex: none;
  font-size: var(--font-size-xs);
  color: var(--color-warning);
}

.conversation-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conversation-meta {
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conversation-category {
  margin-right: var(--space-1);
  padding: 0 var(--space-1);
  color: var(--color-text-secondary);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.conversation-actions {
  position: absolute;
  top: 50%;
  right: var(--space-1);
  display: flex;
  align-items: center;
  gap: 2px;
  pointer-events: none;
  transform: translateY(-50%);
}

.conversation-action {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  padding: 0;
  font-size: var(--font-size-sm);
  line-height: 1;
  color: var(--color-text-tertiary);
  cursor: pointer;
  visibility: hidden;
  background: none;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  opacity: 0;
  transition: color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    opacity var(--duration-fast) var(--ease-standard);
}

.conversation-row:hover .conversation-actions,
.conversation-row:focus-within .conversation-actions,
.conversation-row.is-active .conversation-actions {
  pointer-events: auto;
}

.conversation-row:hover .conversation-action,
.conversation-row:focus-within .conversation-action,
.conversation-row.is-active .conversation-action {
  visibility: visible;
  opacity: 1;
}

.conversation-pin.is-pinned {
  color: var(--color-primary);
  visibility: visible;
  pointer-events: auto;
  opacity: 1;
}

.conversation-action:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-surface);
  border-color: var(--color-border);
}

.conversation-more {
  font-size: var(--font-size-lg);
  line-height: 1;
}

.chat-pane {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
}

.chat-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--color-border);
}

.chat-header-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-2);
}

.usage-badge {
  padding: 2px var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-page);
  border-radius: var(--radius-sm);
  white-space: nowrap;
}

.chat-title {
  margin: 0;
  font-size: var(--font-size-lg);
  color: var(--color-text-primary);
}

.chat-desc {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.chat-alert {
  margin: var(--space-2) var(--space-4) 0;
}

.chat-body {
  flex: 1;
  min-height: 0;
  padding: var(--space-4);
  overflow-y: auto;
}

.chat-loading {
  padding: var(--space-2);
}

.message-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

/* 消息首次出现时轻微上移淡入，流式增量不会重复触发 */
.message-list > * {
  animation: message-in var(--duration-base) var(--ease-out) both;
}

@keyframes message-in {
  from {
    opacity: 0;
    transform: translateY(6px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

.confirm-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-4);
  background-color: var(--color-bg-page);
  border-top: 1px solid var(--color-border);
}

.confirm-text {
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.confirm-actions {
  display: flex;
  gap: var(--space-2);
}

.slow-hint {
  padding: var(--space-2) var(--space-4);
  font-size: var(--font-size-xs);
  color: var(--color-warning);
  background-color: var(--color-bg-page);
  border-top: 1px solid var(--color-border);
}

.estimate-hint {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.lock-desc {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-sm);
  line-height: 1.6;
  color: var(--color-text-secondary);
}

.lock-select {
  width: 100%;
}

.chat-input {
  padding: var(--space-3) var(--space-4) var(--space-4);
  border-top: 1px solid var(--color-border);
}

.input-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  margin-top: var(--space-2);
}

.input-actions-left {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-3);
  min-width: 0;
}

.input-hint {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.side-pane {
  display: flex;
  flex-direction: column;
  min-height: 0;
  border-left: 1px solid var(--color-border);
}

.side-tabs {
  display: flex;
  border-bottom: 1px solid var(--color-border);
}

.side-tab {
  flex: 1;
  padding: var(--space-2) 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: none;
  border: none;
  border-bottom: 2px solid transparent;
}

.side-tab.is-active {
  color: var(--color-primary);
  border-bottom-color: var(--color-primary);
}

.side-content {
  flex: 1;
  min-height: 0;
}

@media (max-width: 1080px) {
  .chat-workspace {
    grid-template-columns: 200px minmax(0, 1fr);
  }

  .side-pane {
    display: none;
  }
}
</style>
