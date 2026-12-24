<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { storeToRefs } from 'pinia'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchProjects, updateProject } from '@/api/project'
import { fetchGlobalPapers, fetchProjectPapers } from '@/api/paper'
import {
  createConversation,
  deleteConversation,
  fetchConversation,
  fetchConversationCategories,
  fetchConversations,
  fetchMessages,
  fetchRecentConversation,
  lockConversationModel,
  moveConversationToProject,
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
import { useAssistantStore } from '@/stores/assistant'
import { AGENT_FEATURES } from '@/config/features'
import type {
  AgentRunDetail,
  AgentPlanView,
  ChatMessage,
  CitationItem,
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
import type { GlobalPaperItem } from '@/types/paper'
import type { Project } from '@/types/project'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import MessageBubble from './MessageBubble.vue'
import ConversationListItem from './ConversationListItem.vue'
import CitationPanel from './CitationPanel.vue'
import AgentTracePanel from './AgentTracePanel.vue'
import GlossaryPanel from './GlossaryPanel.vue'
import GraphEvidencePanel from './GraphEvidencePanel.vue'

interface Props {
  /** 项目工作台传入；为空表示全局助手 */
  projectId?: number
  /** 路由中的会话编号 */
  conversationId?: number
  /** 展示形态：完整页面 / 右侧抽屉 / 页内主窗口 */
  mode?: 'page' | 'drawer' | 'window'
  /** 阅读器或主窗口传入的论文上下文 */
  paperId?: number
  /** 阅读器当前页码 */
  pageNumber?: number
  /** 阅读器当前选区文本 */
  selectedText?: string
}

const props = withDefaults(defineProps<Props>(), { mode: 'page' })

const emit = defineEmits<{
  'select-conversation': [id: number]
}>()

const router = useRouter()
const chatRun = useChatRun()
const assistant = useAssistantStore()
const isDrawer = computed(() => props.mode === 'drawer')
const isPage = computed(() => props.mode === 'page')
const isOverlay = computed(() => props.mode !== 'page')

const conversations = ref<ConversationItem[]>([])
/** 工作区侧栏数据：全部未归档会话与已归档会话 */
const workspaceConversations = ref<ConversationItem[]>([])
const archivedConversations = ref<ConversationItem[]>([])
const workspaceLoading = ref(false)
/** 项目文件夹展开状态：按项目独立保存 */
const expandedProjectIds = ref<Record<number, boolean>>({})
const archivedExpanded = ref(false)
/** 会话迁移到项目的弹窗状态 */
const moveDialogVisible = ref(false)
const moveTargetConversation = ref<ConversationItem | null>(null)
const moveTargetProjectId = ref<number | null>(null)
const moveSaving = ref(false)
const messages = ref<ChatMessage[]>([])
const activeId = ref<number | null>(props.conversationId ?? null)
const activeTitle = ref<string | null>(null)
const currentRun = ref<AgentRunDetail | null>(null)
function findConversation(id: number): ConversationItem | undefined {
  return (
    conversations.value.find((item) => item.id === id) ??
    workspaceConversations.value.find((item) => item.id === id) ??
    archivedConversations.value.find((item) => item.id === id)
  )
}
/** 当前打开的会话（含锁定模型与有效默认） */
const activeConversation = computed(
  () => findConversation(activeId.value ?? -1) ?? null,
)
/** 顶部归属面包屑：项目名或普通对话 */
const activeProjectName = computed(() => {
  const projectId = activeConversation.value?.projectId ?? selectedProjectId.value
  if (activeConversation.value?.projectId == null && scopeMode.value !== 'PROJECT') {
    return ''
  }
  if (projectId == null) {
    return ''
  }
  return projects.value.find((item) => item.id === projectId)?.name ?? '项目'
})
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
/** 输入草稿与 store 同步，抽屉/主窗口切换时不丢失 */
const input = ref(assistant.draft)
watch(input, (value) => {
  assistant.draft = value
})
type SideSectionKey = 'citations' | 'evidence' | 'agent' | 'glossary' | 'run'
const sideSections = ref<Record<SideSectionKey, boolean>>({
  citations: true,
  evidence: false,
  agent: false,
  glossary: false,
  run: false,
})
const sidebarCollapsed = ref(false)
/** 右侧信息面板默认折叠，把横向空间让给 AI 对话；可在头部按钮或各折叠框展开 */
const sideCollapsed = ref(true)
/** 科研助手页面：左侧会话/资料抽屉默认关闭，按需覆盖展开 */
const internalSidebarOpen = ref(false)
const sidebarTab = ref<'conversations' | 'materials'>('conversations')
/** 科研助手页面：右侧引用/证据/运行详情抽屉默认关闭 */
const sideDrawerOpen = ref(false)
/** 是否吸附在消息底部：用户向上查看历史时不强制打断阅读位置 */
const stickToBottom = ref(true)
const inputRef = ref<{ focus: () => void } | null>(null)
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
/** 侧栏范围：项目 / 通用提问 / 未归属项目论文 */
const scopeMode = ref<'PROJECT' | 'GENERAL' | 'UNASSIGNED_PAPER'>('PROJECT')
/** 主窗口/页面侧栏选中的论文 */
const selectedPaperId = ref<number | null>(props.paperId ?? null)
const paperKeyword = ref('')
/** 当前范围下全部会话，用于推导未归属项目论文列表 */
const scopeConversations = ref<ConversationItem[]>([])
/** 项目下真实文献列表（不依赖是否已有会话），用于三级侧栏论文选择 */
const projectPapers = ref<Array<{ paperId: number; title: string }>>([])
const paperOptions = computed(() => {
  const keyword = paperKeyword.value.trim().toLowerCase()
  if (scopeMode.value === 'PROJECT') {
    return projectPapers.value.filter((item) => !keyword || item.title.toLowerCase().includes(keyword))
  }
  const map = new Map<number, { paperId: number; title: string; lastAt: string | null }>()
  for (const item of scopeConversations.value) {
    if (item.paperId === null) {
      continue
    }
    if (!map.has(item.paperId)) {
      map.set(item.paperId, {
        paperId: item.paperId,
        title: item.paperTitle || `论文 #${item.paperId}`,
        lastAt: item.lastMessageAt,
      })
    }
  }
  return [...map.values()]
    .filter((item) => !keyword || item.title.toLowerCase().includes(keyword))
    .sort((a, b) => (b.lastAt ?? '').localeCompare(a.lastAt ?? ''))
})
function sortByRecent(list: ConversationItem[]): ConversationItem[] {
  return [...list].sort((a, b) =>
    (b.lastMessageAt ?? b.createdAt ?? '').localeCompare(a.lastMessageAt ?? a.createdAt ?? ''),
  )
}

/** 普通对话：project_id 为空的全部未归档会话，按最近更新时间排序 */
const ordinaryConversations = computed(() =>
  sortByRecent(workspaceConversations.value.filter((item) => item.projectId === null)),
)

/** 项目文件夹 → 该项目下的会话，按最近更新时间排序 */
const projectConversationMap = computed<Record<number, ConversationItem[]>>(() => {
  const map: Record<number, ConversationItem[]> = {}
  for (const conversation of workspaceConversations.value) {
    if (conversation.projectId === null) {
      continue
    }
    const list = map[conversation.projectId] ?? []
    list.push(conversation)
    map[conversation.projectId] = list
  }
  for (const key of Object.keys(map)) {
    map[Number(key)] = sortByRecent(map[Number(key)])
  }
  return map
})

/** 侧栏统一搜索：项目名称与跨项目会话标题 */
const workspaceSearchActive = computed(() => keyword.value.trim().length > 0)
const searchProjectGroups = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) {
    return []
  }
  return projects.value
    .map((project) => {
      const convs = projectConversationMap.value[project.id] ?? []
      const nameMatch = project.name.toLowerCase().includes(kw)
      const matched = nameMatch
        ? convs
        : convs.filter((item) => (item.title ?? '').toLowerCase().includes(kw))
      return { project, conversations: matched }
    })
    .filter((group) => group.project.name.toLowerCase().includes(kw) || group.conversations.length > 0)
})
const searchOrdinaryConversations = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) {
    return []
  }
  return ordinaryConversations.value.filter((item) =>
    (item.title ?? '').toLowerCase().includes(kw),
  )
})

/** 项目选择器绑定值：0 通用提问，-1 未归属项目论文，其余为项目编号 */
const projectSelectorValue = computed<number>(() => {
  if (scopeMode.value === 'GENERAL') {
    return 0
  }
  if (scopeMode.value === 'UNASSIGNED_PAPER') {
    return -1
  }
  return selectedProjectId.value ?? 0
})
const hasPaperContext = computed(() => (props.paperId ?? null) !== null)
const selectionChipText = computed(() => (props.selectedText ?? '').trim())

/** 科研助手页面欢迎页：新建会话或尚未产生消息时展示 */
const showWelcome = computed(() => isPage.value && !loadingMessages.value && messages.value.length === 0)

/** 输入框上方的轻量科研上下文提示 */
const contextHintText = computed(() => {
  if (scopeMode.value === 'GENERAL') {
    return '当前范围：全部文献与已审核知识'
  }
  if (scopeMode.value === 'UNASSIGNED_PAPER') {
    return `当前范围：未归属项目论文 · ${paperOptions.value.length} 篇`
  }
  const project = projects.value.find((item) => item.id === selectedProjectId.value)
  const projectName = project?.name || '当前项目'
  const selectedPaper = selectedPaperId.value !== null
    ? projectPapers.value.find((item) => item.paperId === selectedPaperId.value)
    : null
  const paperSuffix = selectedPaper ? ` · 当前论文：${selectedPaper.title}` : ''
  return `当前项目：${projectName} · 已关联资料：${projectPapers.value.length} 篇文献${paperSuffix}`
})

const QUICK_PROMPTS: Array<{ title: string; desc: string; prompt: string }> = [
  {
    title: '总结论文',
    desc: '提取研究方法、实验结果和创新点',
    prompt: '请总结当前项目中的核心论文，提炼研究方法、实验结果和创新点。',
  },
  {
    title: '对比文献',
    desc: '比较不同论文的研究思路和方法',
    prompt: '请对比当前项目中的多篇文献，比较它们的研究思路、方法和差异。',
  },
  {
    title: '探索知识关系',
    desc: '发现研究主题之间的联系',
    prompt: '请梳理当前项目知识图谱中的关键知识关系，并说明对应的证据来源。',
  },
  {
    title: '科研问题分析',
    desc: '围绕研究问题寻找证据和思路',
    prompt: '请围绕我的研究问题，结合项目文献与已审核知识给出有证据支持的分析思路。',
  },
]

function useQuickPrompt(prompt: string): void {
  input.value = prompt
  stickToBottom.value = true
  void nextTick(() => inputRef.value?.focus())
}

/** 输入框「+」：为当前对话添加不同项目/论文作为附加参考资料 */
interface ContextAttachment {
  key: string
  type: 'project' | 'paper'
  id: number
  label: string
  sublabel: string
}

const contextAttachments = ref<ContextAttachment[]>([])
const contextPickerOpen = ref(false)
const contextPickerTab = ref<'all' | 'project' | 'paper'>('all')
const contextPickerKeyword = ref('')
const globalPapers = ref<GlobalPaperItem[]>([])
const loadingGlobalPapers = ref(false)

const pickerProjects = computed(() => {
  const keyword = contextPickerKeyword.value.trim().toLowerCase()
  return projects.value.filter((item) => !keyword || item.name.toLowerCase().includes(keyword))
})

const pickerPapers = computed(() => {
  const keyword = contextPickerKeyword.value.trim().toLowerCase()
  return globalPapers.value.filter((item) => {
    if (!keyword) {
      return true
    }
    const authors = (item.authors ?? []).join(' ').toLowerCase()
    return (item.title ?? '').toLowerCase().includes(keyword) || authors.includes(keyword)
  })
})

async function loadGlobalPapersForPicker(): Promise<void> {
  if (globalPapers.value.length > 0 || loadingGlobalPapers.value) {
    return
  }
  loadingGlobalPapers.value = true
  try {
    const result = await fetchGlobalPapers({ pageNum: 1, pageSize: 100 })
    globalPapers.value = result.records
  } catch {
    globalPapers.value = []
  } finally {
    loadingGlobalPapers.value = false
  }
}

function toggleContextPicker(): void {
  contextPickerOpen.value = !contextPickerOpen.value
  if (contextPickerOpen.value) {
    void loadGlobalPapersForPicker()
  }
}

function attachmentSelected(key: string): boolean {
  return contextAttachments.value.some((item) => item.key === key)
}

function toggleProjectAttachment(project: Project): void {
  const key = `project-${project.id}`
  if (attachmentSelected(key)) {
    contextAttachments.value = contextAttachments.value.filter((item) => item.key !== key)
    return
  }
  contextAttachments.value = [
    ...contextAttachments.value,
    { key, type: 'project', id: project.id, label: project.name, sublabel: '项目' },
  ]
}

function togglePaperAttachment(paper: GlobalPaperItem): void {
  const key = `paper-${paper.id}`
  if (attachmentSelected(key)) {
    contextAttachments.value = contextAttachments.value.filter((item) => item.key !== key)
    return
  }
  const meta = [paper.authors?.[0], paper.publicationYear].filter(Boolean).join(' · ')
  contextAttachments.value = [
    ...contextAttachments.value,
    {
      key,
      type: 'paper',
      id: paper.id,
      label: paper.title || `文献 #${paper.id}`,
      sublabel: meta || `文献 #${paper.id}`,
    },
  ]
}

function removeAttachment(key: string): void {
  contextAttachments.value = contextAttachments.value.filter((item) => item.key !== key)
}

function buildContextNote(): string {
  if (contextAttachments.value.length === 0) {
    return ''
  }
  const projectLabels = contextAttachments.value
    .filter((item) => item.type === 'project')
    .map((item) => `${item.label}（项目 ID ${item.id}）`)
  const paperLabels = contextAttachments.value
    .filter((item) => item.type === 'paper')
    .map((item) => `《${item.label}》（文献 #${item.id}）`)
  const parts: string[] = []
  if (projectLabels.length > 0) {
    parts.push(`项目：${projectLabels.join('、')}`)
  }
  if (paperLabels.length > 0) {
    parts.push(`论文：${paperLabels.join('、')}`)
  }
  return `【本轮附加参考资料】${parts.join('；')}。回答时请优先结合这些项目与论文的资料；如需其他资料可继续检索。`
}

function openMaterialsDrawer(): void {
  sidebarTab.value = 'materials'
  internalSidebarOpen.value = true
}

function openSideDrawer(section: SideSectionKey): void {
  sideDrawerOpen.value = true
  sideSections.value[section] = true
}

function closePageDrawers(): void {
  internalSidebarOpen.value = false
  sideDrawerOpen.value = false
}

/** 科研助手页面顶部更多操作菜单 */
function handlePageMoreCommand(command: unknown): void {
  if (command === 'rename') {
    if (activeConversation.value) {
      void handleRenameConversation(activeConversation.value)
    }
  } else if (command === 'favorite') {
    if (activeConversation.value) {
      void toggleFavorite(activeConversation.value)
    }
  } else if (command === 'delete') {
    handleDeleteActive()
  } else if (command === 'run-details') {
    openSideDrawer('run')
  } else if (command === 'scope') {
    openMaterialsDrawer()
  }
}

async function handleSidebarSelect(conversationId: number): Promise<void> {
  const target = findConversation(conversationId)
  if (target) {
    applyConversationScope(target)
  }
  await selectConversation(conversationId)
  if (isPage.value) {
    internalSidebarOpen.value = false
  }
}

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
/** 输入非空即可发送：无会话时自动创建；未选项目按通用对话处理 */
const canSend = computed(
  () => input.value.trim().length > 0 && !sending.value && !running.value,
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
/** 当前选择模型名称：顶部精简栏与运行详情展示 */
const currentModelName = computed(() => {
  if (!selectedProfileId.value) {
    return '平台默认模型'
  }
  const profile = modelProfiles.value.find((item) => item.id === selectedProfileId.value)
  return profile ? `${profile.name} · ${profile.modelName}` : '平台默认模型'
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

function displayContent(message: ChatMessage): string {
  let content = message.content
  if (running.value && message.agentRunId !== null && message.agentRunId === chatRun.runId.value) {
    content = chatRun.content.value || message.content
  }
  if (message.role === 'ASSISTANT') {
    // 历史回答可能带有旧版来源标签，展示时去除，直接呈现自然回答
    content = content
      .replace(/【(?:原文事实|模型归纳|模型推断)】/g, '')
      .replace(/^[ \t]+/gm, '')
  }
  return content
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
  const base: ConversationQuery = {
    keyword: keyword.value.trim() || undefined,
    favoriteOnly: favoriteOnly.value || undefined,
    category: categoryFilter.value ?? undefined,
    pageNum: 1,
    pageSize: 50,
  }
  if (props.mode === 'drawer') {
    return { ...base, paperId: props.paperId }
  }
  if (scopeMode.value === 'GENERAL') {
    return { ...base, scope: 'GENERAL' }
  }
  if (scopeMode.value === 'UNASSIGNED_PAPER') {
    return { ...base, scope: 'UNASSIGNED_PAPER', paperId: selectedPaperId.value ?? undefined }
  }
  return {
    ...base,
    projectId: selectedProjectId.value ?? undefined,
    paperId: selectedPaperId.value ?? undefined,
  }
}

/** 范围级会话（不带标题/收藏过滤），用于推导论文列表 */
function scopeQuery(): ConversationQuery {
  if (scopeMode.value === 'GENERAL') {
    return { scope: 'GENERAL', pageNum: 1, pageSize: 100 }
  }
  if (scopeMode.value === 'UNASSIGNED_PAPER') {
    return { scope: 'UNASSIGNED_PAPER', pageNum: 1, pageSize: 100 }
  }
  return { projectId: selectedProjectId.value ?? undefined, pageNum: 1, pageSize: 100 }
}

async function loadScopeConversations(): Promise<void> {
  if (props.mode === 'drawer') {
    return
  }
  try {
    const result = await fetchConversations(scopeQuery())
    scopeConversations.value = result.records
  } catch {
    scopeConversations.value = []
  }
}

/** 项目范围论文列表直接取项目文献，保证没有会话的论文也能在侧栏展示与选中 */
async function loadProjectPapers(): Promise<void> {
  if (props.mode === 'drawer' || scopeMode.value !== 'PROJECT' || selectedProjectId.value === null) {
    projectPapers.value = []
    return
  }
  try {
    const result = await fetchProjectPapers(selectedProjectId.value, { pageNum: 1, pageSize: 100 })
    projectPapers.value = result.records.map((item) => ({
      paperId: item.paperId,
      title: item.title || `论文 #${item.paperId}`,
    }))
  } catch {
    projectPapers.value = []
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
    if (props.mode !== 'drawer') {
      void loadScopeConversations()
      void loadProjectPapers()
    }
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
    if (props.mode !== 'drawer') {
      void loadScopeConversations()
      void loadProjectPapers()
    }
  } catch {
    // 列表刷新失败不影响当前对话
  }
}

/** 加载左侧工作区数据：全部未归档会话与已归档会话，按项目/普通对话分组展示 */
async function loadWorkspaceConversations(): Promise<void> {
  if (isDrawer.value) {
    return
  }
  workspaceLoading.value = true
  try {
    const [all, archived] = await Promise.all([
      fetchConversations({ pageNum: 1, pageSize: 100 }),
      fetchConversations({ archived: true, pageNum: 1, pageSize: 100 }),
    ])
    workspaceConversations.value = all.records
    archivedConversations.value = archived.records
    const active = findConversation(activeId.value ?? -1)
    if (active?.projectId != null) {
      expandedProjectIds.value[active.projectId] = true
    }
  } catch {
    // 侧栏分组加载失败不影响当前对话
  } finally {
    workspaceLoading.value = false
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
  await Promise.all([loadConversationsQuiet(), loadWorkspaceConversations(), loadCategories()])
}

async function selectConversation(conversationId: number): Promise<void> {
  if (activeId.value === conversationId) {
    return
  }
  const target = findConversation(conversationId)
  activeTitle.value = target?.title ?? null
  selectedProfileId.value = target?.effectiveModelProfileId ?? 0
  if (target?.projectId != null) {
    expandedProjectIds.value[target.projectId] = true
  }
  chatRun.reset()
  feedbackMap.value = {}
  activeId.value = conversationId
  stickToBottom.value = true
  contextAttachments.value = []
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
    stickToBottom.value = true
    scrollToBottom(true)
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
  stickToBottom.value = true
  try {
    // 尚未选中会话时先自动创建，用户无需手动新建话题
    const conversationId = activeId.value ?? (await ensureConversation(content))
    // 阅读器抽屉携带选区上下文；主窗口/页面提问不带选区
    const selection = isDrawer.value && hasPaperContext.value ? assistant.currentSelection() : null
    await sendMessage(
      conversationId,
      content,
      selectedProfileId.value || null,
      selection,
      buildContextNote() || null,
    )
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
  stickToBottom.value = true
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
      query: {
        page: String(citation.pageNumber),
        ...(currentRun.value?.projectId
          ? { projectId: String(currentRun.value.projectId) }
          : {}),
      },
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

/** 根据当前侧栏选择生成会话归属参数 */
function conversationBinding(): { projectId?: number | null; paperId?: number | null } {
  if (props.mode === 'drawer') {
    const paperId = props.paperId ?? null
    const projectId = props.projectId ?? (paperId ? null : assistant.context.projectId)
    return {
      projectId: paperId ? projectId ?? null : projectId ?? null,
      paperId,
    }
  }
  if (scopeMode.value === 'GENERAL') {
    return {}
  }
  if (scopeMode.value === 'UNASSIGNED_PAPER') {
    return { paperId: selectedPaperId.value }
  }
  return { projectId: selectedProjectId.value, paperId: selectedPaperId.value }
}

/** 应用最近会话/路由会话，恢复三级侧栏选择 */
function applyConversationScope(conversation: ConversationItem): void {
  activeTitle.value = conversation.title
  if (conversation.paperId !== null) {
    selectedPaperId.value = conversation.paperId
    scopeMode.value = conversation.projectId !== null ? 'PROJECT' : 'UNASSIGNED_PAPER'
  } else if (conversation.projectId !== null) {
    scopeMode.value = 'PROJECT'
    selectedPaperId.value = null
  } else {
    scopeMode.value = 'GENERAL'
    selectedPaperId.value = null
  }
  if (conversation.projectId !== null) {
    selectedProjectId.value = conversation.projectId
  } else {
    selectedProjectId.value = null
  }
}

async function loadProjects(): Promise<void> {
  if (props.mode === 'drawer') {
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
}

/** 全局助手加载可选项目，并优先定位路由会话或最近活跃会话 */
async function initProjectScope(): Promise<void> {
  await loadProjects()
  if (props.projectId !== undefined) {
    scopeMode.value = 'PROJECT'
    selectedProjectId.value = props.projectId
    if (props.conversationId !== undefined) {
      try {
        const conversation = await fetchConversation(props.conversationId)
        applyConversationScope(conversation)
      } catch {
        // 会话不可用时保持项目范围
      }
    }
    return
  }
  if (props.conversationId !== undefined) {
    try {
      const conversation = await fetchConversation(props.conversationId)
      applyConversationScope(conversation)
      return
    } catch {
      // 会话不存在或无权访问时回落最近会话
    }
  }
  if (props.mode !== 'drawer') {
    try {
      const recent = await fetchRecentConversation()
      if (recent) {
        if (recent.projectId !== null) {
          selectedProjectId.value = recent.projectId
        }
        if (recent.paperId !== null) {
          selectedPaperId.value = recent.paperId
          scopeMode.value = recent.projectId !== null ? 'PROJECT' : 'UNASSIGNED_PAPER'
        } else if (recent.projectId !== null) {
          scopeMode.value = 'PROJECT'
        } else {
          scopeMode.value = 'GENERAL'
          selectedProjectId.value = null
        }
        activeId.value = recent.conversationId
        activeTitle.value = null
        return
      }
    } catch {
      // 最近会话查询失败不阻断进入通用提问
    }
    scopeMode.value = 'GENERAL'
    selectedProjectId.value = null
    selectedPaperId.value = null
  }
}

/** 项目选择器变化：切换范围并清空当前对话 */
async function handleProjectSelectorChange(value: number): Promise<void> {
  if (value === 0) {
    scopeMode.value = 'GENERAL'
    selectedProjectId.value = null
  } else if (value === -1) {
    scopeMode.value = 'UNASSIGNED_PAPER'
    selectedProjectId.value = null
  } else {
    scopeMode.value = 'PROJECT'
    selectedProjectId.value = value
  }
  selectedPaperId.value = null
  paperKeyword.value = ''
  activeId.value = null
  activeTitle.value = null
  messages.value = []
  currentRun.value = null
  feedbackMap.value = {}
  chatRun.reset()
  await loadConversations()
  await loadScopeConversations()
  await loadProjectPapers()
  if (conversations.value.length > 0) {
    await selectConversation(conversations.value[0].id)
  }
}

/** 切换论文：清空当前对话并载入该论文最近会话 */
async function handleSelectPaper(paperId: number): Promise<void> {
  selectedPaperId.value = selectedPaperId.value === paperId ? null : paperId
  activeId.value = null
  activeTitle.value = null
  messages.value = []
  currentRun.value = null
  feedbackMap.value = {}
  chatRun.reset()
  await loadConversations()
  if (conversations.value.length > 0) {
    await selectConversation(conversations.value[0].id)
  }
}

function activateNewConversation(conversation: ConversationItem): void {
  chatRun.reset()
  messages.value = []
  currentRun.value = null
  feedbackMap.value = {}
  activeId.value = conversation.id
  activeTitle.value = conversation.title
  selectedProfileId.value = conversation.effectiveModelProfileId ?? 0
  stickToBottom.value = true
  contextAttachments.value = []
  emit('select-conversation', conversation.id)
  if (isPage.value) {
    internalSidebarOpen.value = false
  }
}

/** 一键开启新对话：按当前选择创建项目会话、论文会话或通用会话 */
async function handleCreate(): Promise<void> {
  creating.value = true
  try {
    const binding = conversationBinding()
    const conversation = await createConversation({
      projectId: binding.projectId ?? undefined,
      paperId: binding.paperId ?? undefined,
    })
    activateNewConversation(conversation)
    await refreshConversationList()
  } catch (error) {
    ElMessage.error(messageOf(error, '新建对话失败'))
  } finally {
    creating.value = false
  }
}

/** 侧栏顶部「新建对话」：始终创建不绑定任何项目的普通对话 */
async function handleCreateOrdinary(): Promise<void> {
  creating.value = true
  try {
    const conversation = await createConversation({})
    scopeMode.value = 'GENERAL'
    selectedProjectId.value = null
    selectedPaperId.value = null
    paperKeyword.value = ''
    activateNewConversation(conversation)
    await refreshConversationList()
    await loadConversations()
  } catch (error) {
    ElMessage.error(messageOf(error, '新建对话失败'))
  } finally {
    creating.value = false
  }
}

/** 项目文件夹内新建对话：自动绑定该项目，不要求再次选择项目 */
async function handleCreateInProject(project: Project): Promise<void> {
  creating.value = true
  try {
    const conversation = await createConversation({ projectId: project.id })
    scopeMode.value = 'PROJECT'
    selectedProjectId.value = project.id
    selectedPaperId.value = null
    paperKeyword.value = ''
    expandedProjectIds.value[project.id] = true
    activateNewConversation(conversation)
    await refreshConversationList()
    await loadConversations()
    await loadScopeConversations()
    await loadProjectPapers()
  } catch (error) {
    ElMessage.error(messageOf(error, '新建项目对话失败'))
  } finally {
    creating.value = false
  }
}

/** 无会话直接提问时按当前选择自动创建，标题取首条提问便于后续识别 */
async function ensureConversation(firstQuestion: string): Promise<number> {
  const title = firstQuestion.length > 30 ? `${firstQuestion.slice(0, 30)}…` : firstQuestion
  const binding = conversationBinding()
  const conversation = await createConversation({
    projectId: binding.projectId ?? undefined,
    paperId: binding.paperId ?? undefined,
    title,
  })
  activeId.value = conversation.id
  activeTitle.value = conversation.title
  selectedProfileId.value = conversation.effectiveModelProfileId ?? 0
  emit('select-conversation', conversation.id)
  await refreshConversationList()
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

async function handleArchive(conversation: ConversationItem): Promise<void> {
  const archived = conversation.archived !== 1
  try {
    await updateConversation(conversation.id, { archived })
    ElMessage.success(archived ? '已归档会话' : '已取消归档')
    await refreshConversationList()
  } catch (error) {
    ElMessage.error(messageOf(error, '归档操作失败'))
  }
}

function openMoveDialog(conversation: ConversationItem): void {
  moveTargetConversation.value = conversation
  moveTargetProjectId.value = conversation.projectId
  moveDialogVisible.value = true
}

async function confirmMoveProject(): Promise<void> {
  const target = moveTargetConversation.value
  const projectId = moveTargetProjectId.value
  if (!target || projectId === null) {
    ElMessage.warning('请选择目标项目')
    return
  }
  moveSaving.value = true
  try {
    const updated = await moveConversationToProject(target.id, projectId)
    expandedProjectIds.value[projectId] = true
    if (activeId.value === updated.id) {
      applyConversationScope(updated)
    }
    moveDialogVisible.value = false
    ElMessage.success('已移动会话到项目')
    await refreshConversationList()
    await loadConversations()
    await loadScopeConversations()
    await loadProjectPapers()
  } catch (error) {
    ElMessage.error(messageOf(error, '移动会话失败'))
  } finally {
    moveSaving.value = false
  }
}

async function handleRemoveFromProject(conversation: ConversationItem): Promise<void> {
  try {
    await ElMessageBox.confirm(
      '移出项目只会改变会话归属，历史消息与论文引用仍会保留；科研资料范围需要重新确认。',
      '移出项目',
      {
        type: 'warning',
        confirmButtonText: '移出项目',
        cancelButtonText: '取消',
      },
    )
  } catch {
    return
  }
  try {
    const updated = await moveConversationToProject(conversation.id, null)
    if (activeId.value === updated.id) {
      applyConversationScope(updated)
    }
    ElMessage.success('已移出项目，归入普通对话')
    await refreshConversationList()
    await loadConversations()
    await loadScopeConversations()
    await loadProjectPapers()
  } catch (error) {
    ElMessage.error(messageOf(error, '移出项目失败'))
  }
}

function toggleProjectExpand(projectId: number): void {
  expandedProjectIds.value[projectId] = !expandedProjectIds.value[projectId]
}

async function handleRenameProject(project: Project): Promise<void> {
  let name = ''
  try {
    const result = await ElMessageBox.prompt('请输入新的项目名称', '重命名项目', {
      confirmButtonText: '保存',
      cancelButtonText: '取消',
      inputValue: project.name,
      inputValidator: (value: string) => (value && value.trim().length > 0 ? true : '项目名称不能为空'),
    })
    name = result.value.trim()
  } catch {
    return
  }
  try {
    await updateProject(project.id, {
      name,
      description: project.description,
      researchField: project.researchField,
      startDate: project.startDate,
      endDate: project.endDate,
      status: project.status,
      version: project.version,
    })
    ElMessage.success('已重命名项目')
    await loadProjects()
    await loadWorkspaceConversations()
  } catch (error) {
    ElMessage.error(messageOf(error, '重命名项目失败'))
  }
}

function handleProjectCommand(project: Project, command: unknown): void {
  if (command === 'new-chat') {
    void handleCreateInProject(project)
  } else if (command === 'open') {
    void router.push(`/projects/${project.id}`)
  } else if (command === 'settings') {
    void router.push(`/projects/${project.id}/settings`)
  } else if (command === 'rename') {
    void handleRenameProject(project)
  } else if (command === 'materials') {
    void router.push(`/projects/${project.id}/literature`)
  }
}

/** 右侧折叠框：引用 / 证据 / Agent / 术语可分别展开与收起 */
function toggleSideSection(key: SideSectionKey): void {
  sideSections.value[key] = !sideSections.value[key]
}

/** 抽屉展开为主窗口（不改变 URL、不卸载底层页面） */
function handleExpandWindow(): void {
  assistant.expand()
}

function handleCollapseWindow(): void {
  assistant.collapse()
}

function handleCloseOverlay(): void {
  assistant.close()
}

/** 在科研助手页面打开当前会话；无会话时打开科研助手首页 */
function handleOpenInAssistant(): void {
  const target =
    activeId.value !== null
      ? { name: 'assistant-conversation', params: { conversationId: activeId.value } }
      : { name: 'assistant' }
  assistant.close()
  void router.push(target)
}

/** 点击选区提示条：把选中原文填入输入框，便于继续追问 */
function fillSelectedText(): void {
  const quote = selectionChipText.value
  if (!quote) {
    return
  }
  input.value = input.value.trim() ? `${input.value.trim()} ${quote}` : quote
  void nextTick(() => inputRef.value?.focus())
}

/** 抽屉切换会话下拉选择 */
function handleSwitchConversation(command: unknown): void {
  const id = Number(command)
  if (Number.isFinite(id) && id > 0) {
    void selectConversation(id)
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
  } else if (command === 'move') {
    openMoveDialog(conversation)
  } else if (command === 'remove-project') {
    void handleRemoveFromProject(conversation)
  } else if (command === 'archive') {
    void handleArchive(conversation)
  } else if (command === 'delete') {
    void handleDelete(conversation.id)
  }
}

/** 记录当前是否位于消息底部附近 */
function updateStickToBottom(): void {
  const el = chatBody.value
  if (!el) {
    return
  }
  stickToBottom.value = el.scrollHeight - el.scrollTop - el.clientHeight < 80
}

/** 仅当用户在底部（或强制滚动）时跟随新内容，避免打断查看历史消息 */
function scrollToBottom(force = false): void {
  if (!force && !stickToBottom.value) {
    return
  }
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

/** 阅读器切换论文：重新迁移本地历史并载入该论文最近会话 */
watch(
  () => props.paperId,
  async (value, oldValue) => {
    if (!isDrawer.value || value === oldValue) {
      return
    }
    activeId.value = null
    activeTitle.value = null
    messages.value = []
    currentRun.value = null
    feedbackMap.value = {}
    chatRun.reset()
    if (!value) {
      return
    }
    const warning = await assistant.migrateLegacyReaderHistory(value, props.projectId ?? null)
    if (warning) {
      ElMessage.warning(warning)
    }
    await loadConversations()
    if (conversations.value.length > 0) {
      await selectConversation(conversations.value[0].id)
    }
  },
)

/** 抽屉展开为主窗口：补齐项目与范围会话列表，不打断当前会话与运行 */
watch(
  () => props.mode,
  async (value, oldValue) => {
    if (oldValue !== 'drawer' || value === 'drawer') {
      return
    }
    await loadProjects()
    if (props.paperId) {
      selectedPaperId.value = props.paperId
      scopeMode.value = props.projectId ? 'PROJECT' : 'UNASSIGNED_PAPER'
    }
    if (props.projectId) {
      selectedProjectId.value = props.projectId
    }
    await loadScopeConversations()
    await loadProjectPapers()
  },
)

/** 快捷键/选区提问触发输入框聚焦 */
watch(
  () => assistant.focusTick,
  () => {
    if (isOverlay.value) {
      void nextTick(() => inputRef.value?.focus())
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
  // 阅读器首次打开：自动迁移旧本地历史到后端论文会话
  if (isDrawer.value && props.paperId) {
    const warning = await assistant.migrateLegacyReaderHistory(
      props.paperId,
      props.projectId ?? null,
    )
    if (warning) {
      ElMessage.warning(warning)
    }
  }
  await initProjectScope()
  await loadConversations()
  if (!isDrawer.value) {
    await loadWorkspaceConversations()
  }
  if (isDrawer.value) {
    if (
      props.conversationId !== undefined &&
      conversations.value.some((item) => item.id === props.conversationId)
    ) {
      if (activeId.value === props.conversationId) {
        await loadMessages(props.conversationId)
      } else {
        await selectConversation(props.conversationId)
      }
      return
    }
    // 阅读器抽屉默认载入当前论文最近一条会话；没有会话时停在空白对话
    if (conversations.value.length > 0) {
      await selectConversation(conversations.value[0].id)
    } else {
      activeId.value = null
      activeTitle.value = null
      chatRun.reset()
    }
    return
  }
  if (activeId.value !== null) {
    await loadMessages(activeId.value)
    return
  }
  // 路由中的会话不可用时回落当前范围最近会话；都没有则停在可直接提问的空态
  activeId.value = null
  activeTitle.value = null
  if (conversations.value.length > 0) {
    await selectConversation(conversations.value[0].id)
  }
})
</script>

<template>
  <section
    class="chat-workspace"
    :class="{
      'is-drawer': isDrawer,
      'is-window': mode === 'window',
      'is-page': mode === 'page',
      'is-sidebar-collapsed': !isPage && sidebarCollapsed,
      'is-side-collapsed': !isPage && sideCollapsed,
      'is-left-open': isPage && internalSidebarOpen,
      'is-right-open': isPage && sideDrawerOpen,
    }"
  >
    <div
      v-if="isPage && (internalSidebarOpen || sideDrawerOpen)"
      class="page-drawer-backdrop"
      @click="closePageDrawers"
    ></div>
    <aside v-if="!isDrawer" class="conversation-pane">
      <template v-if="isPage">
        <div class="drawer-head">
          <span class="drawer-head-title">科研助手</span>
          <div class="drawer-head-actions">
            <button
              type="button"
              class="drawer-head-link"
              @click="sidebarTab = sidebarTab === 'materials' ? 'conversations' : 'materials'"
            >
              {{ sidebarTab === 'materials' ? '返回对话' : '科研资料' }}
            </button>
            <button
              type="button"
              class="header-icon-button"
              title="关闭侧栏"
              aria-label="关闭侧栏"
              @click="internalSidebarOpen = false"
            >
              ×
            </button>
          </div>
        </div>
      </template>
      <div v-show="!isPage || sidebarTab === 'materials'" class="materials-pane">
      <div class="sidebar-scope">
        <span class="scope-label">项目 / 范围</span>
        <el-select
          :model-value="projectSelectorValue"
          class="scope-select"
          size="small"
          filterable
          :loading="loadingProjects"
          @change="handleProjectSelectorChange"
        >
          <el-option :value="0" label="不选项目 / 通用提问" />
          <el-option :value="-1" label="未归属项目论文" />
          <el-option
            v-for="project in projects"
            :key="project.id"
            :label="project.name"
            :value="project.id"
          />
        </el-select>
      </div>
      <div v-if="scopeMode !== 'GENERAL'" class="paper-section">
        <div class="paper-header">
          <span class="pane-title">论文</span>
          <span class="paper-count">{{ paperOptions.length }}</span>
        </div>
        <el-input v-model="paperKeyword" size="small" clearable placeholder="搜索论文" />
        <p v-if="paperOptions.length === 0" class="pane-hint">暂无关联论文，可直接在项目下提问</p>
        <ul v-else class="paper-list">
          <li v-for="paper in paperOptions" :key="paper.paperId">
            <button
              type="button"
              class="paper-item"
              :class="{ 'is-active': paper.paperId === selectedPaperId }"
              :title="paper.title"
              @click="handleSelectPaper(paper.paperId)"
            >
              {{ paper.title }}
            </button>
          </li>
        </ul>
        <p v-if="isPage" class="pane-hint">
          知识库范围随当前项目自动关联；切换项目或论文后，新会话将使用新的资料范围。
        </p>
      </div>
      </div>
      <div v-show="!isPage || sidebarTab === 'conversations'" class="workspace-pane">
        <div class="workspace-search-row">
          <el-input v-model="keyword" size="small" clearable placeholder="搜索项目或对话" />
        </div>
        <button
          type="button"
          class="workspace-new-btn"
          :disabled="creating"
          data-feature="assistant.new-chat"
          @click="handleCreateOrdinary"
        >
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true">
            <path d="M12 5v14M5 12h14" />
          </svg>
          新建对话
        </button>

        <div class="workspace-scroll">
          <!-- 搜索：跨项目搜索项目名称与会话标题 -->
          <template v-if="workspaceSearchActive">
            <p class="workspace-section-label">项目</p>
            <p v-if="searchProjectGroups.length === 0" class="pane-hint">未找到匹配项目</p>
            <div
              v-for="group in searchProjectGroups"
              :key="`search-project-${group.project.id}`"
              class="search-project-group"
            >
              <div class="search-project-name" :title="group.project.name">
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z" />
                </svg>
                <span>{{ group.project.name }}</span>
              </div>
              <ConversationListItem
                v-for="conversation in group.conversations"
                :key="conversation.id"
                :conversation="conversation"
                :active="conversation.id === activeId"
                @select="handleSidebarSelect"
                @command="handleConversationCommand"
              />
              <p v-if="group.conversations.length === 0" class="pane-hint search-hint">
                该项目下暂无匹配对话
              </p>
            </div>
            <p class="workspace-section-label">对话</p>
            <p v-if="searchOrdinaryConversations.length === 0" class="pane-hint">未找到匹配对话</p>
            <ConversationListItem
              v-for="conversation in searchOrdinaryConversations"
              :key="conversation.id"
              :conversation="conversation"
              :active="conversation.id === activeId"
              @select="handleSidebarSelect"
              @command="handleConversationCommand"
            />
          </template>

          <!-- 正常分组：项目（工作区）+ 普通对话 + 已归档 -->
          <template v-else>
            <p v-if="workspaceLoading" class="pane-hint">加载中…</p>
            <template v-else>
              <div class="workspace-section-head">
                <span class="workspace-section-label">项目（工作区）</span>
                <button
                  type="button"
                  class="workspace-section-add"
                  title="新建项目"
                  aria-label="新建项目"
                  @click="router.push('/projects')"
                >
                  +
                </button>
              </div>
              <p v-if="projects.length === 0" class="pane-hint">暂无项目</p>
              <div v-for="project in projects" :key="project.id" class="project-folder">
                <div
                  class="project-folder-row"
                  :class="{ 'is-active': activeConversation?.projectId === project.id }"
                >
                  <button
                    type="button"
                    class="project-folder-toggle"
                    :aria-expanded="Boolean(expandedProjectIds[project.id])"
                    :title="project.name"
                    @click="toggleProjectExpand(project.id)"
                  >
                    <svg
                      v-if="expandedProjectIds[project.id]"
                      viewBox="0 0 24 24"
                      fill="none"
                      stroke="currentColor"
                      stroke-width="1.6"
                      stroke-linecap="round"
                      stroke-linejoin="round"
                      aria-hidden="true"
                    >
                      <path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v1H3z" />
                      <path d="M3 10h18l-2 8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z" />
                    </svg>
                    <svg
                      v-else
                      viewBox="0 0 24 24"
                      fill="none"
                      stroke="currentColor"
                      stroke-width="1.6"
                      stroke-linecap="round"
                      stroke-linejoin="round"
                      aria-hidden="true"
                    >
                      <path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z" />
                    </svg>
                    <span class="project-folder-name">{{ project.name }}</span>
                    <span class="project-folder-count">
                      {{ (projectConversationMap[project.id] ?? []).length }}
                    </span>
                  </button>
                  <span class="project-folder-actions" @click.stop>
                    <button
                      type="button"
                      class="workspace-icon-btn"
                      title="在项目内新建对话"
                      aria-label="在项目内新建对话"
                      @click="handleCreateInProject(project)"
                    >
                      +
                    </button>
                    <el-dropdown
                      trigger="click"
                      placement="bottom-end"
                      @command="handleProjectCommand(project, $event)"
                    >
                      <button type="button" class="workspace-icon-btn" aria-label="更多项目操作">
                        ⋯
                      </button>
                      <template #dropdown>
                        <el-dropdown-menu>
                          <el-dropdown-item command="new-chat">新建项目对话</el-dropdown-item>
                          <el-dropdown-item command="open">打开项目</el-dropdown-item>
                          <el-dropdown-item command="settings">项目设置</el-dropdown-item>
                          <el-dropdown-item command="rename">重命名项目</el-dropdown-item>
                          <el-dropdown-item command="materials">管理项目资料</el-dropdown-item>
                        </el-dropdown-menu>
                      </template>
                    </el-dropdown>
                  </span>
                </div>
                <div
                  v-show="expandedProjectIds[project.id]"
                  class="project-folder-children"
                >
                  <p
                    v-if="(projectConversationMap[project.id] ?? []).length === 0"
                    class="pane-hint project-empty-hint"
                  >
                    暂无对话，点击 + 新建
                  </p>
                  <ConversationListItem
                    v-for="conversation in projectConversationMap[project.id] ?? []"
                    :key="conversation.id"
                    :conversation="conversation"
                    :active="conversation.id === activeId"
                    @select="handleSidebarSelect"
                    @command="handleConversationCommand"
                  />
                </div>
              </div>

              <div class="workspace-section-head">
                <span class="workspace-section-label">对话</span>
                <button
                  type="button"
                  class="workspace-section-add"
                  title="新建普通对话"
                  aria-label="新建普通对话"
                  @click="handleCreateOrdinary"
                >
                  +
                </button>
              </div>
              <p v-if="ordinaryConversations.length === 0" class="pane-hint">
                暂无普通对话，点击上方新建或直接输入问题
              </p>
              <ConversationListItem
                v-for="conversation in ordinaryConversations"
                :key="conversation.id"
                :conversation="conversation"
                :active="conversation.id === activeId"
                @select="handleSidebarSelect"
                @command="handleConversationCommand"
              />

              <div class="workspace-section-head archived-head">
                <button
                  type="button"
                  class="archived-toggle"
                  :aria-expanded="archivedExpanded"
                  @click="archivedExpanded = !archivedExpanded"
                >
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                    <path d="M3 4h18v4H3zM5 8v10a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8M10 12h4" />
                  </svg>
                  <span>已归档</span>
                  <span class="project-folder-count">{{ archivedConversations.length }}</span>
                </button>
              </div>
              <div v-show="archivedExpanded" class="archived-list">
                <p v-if="archivedConversations.length === 0" class="pane-hint">暂无已归档对话</p>
                <ConversationListItem
                  v-for="conversation in archivedConversations"
                  :key="conversation.id"
                  :conversation="conversation"
                  :active="conversation.id === activeId"
                  @select="handleSidebarSelect"
                  @command="handleConversationCommand"
                />
              </div>
            </template>
          </template>
        </div>
      </div>
    </aside>

    <main class="chat-pane">
      <header v-if="isPage" class="page-topbar">
        <div class="topbar-left">
          <button
            type="button"
            class="topbar-icon-btn"
            title="展开会话与科研资料"
            aria-label="展开会话与科研资料"
            @click="internalSidebarOpen = true"
          >
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" aria-hidden="true">
              <path d="M4 7h16M4 12h16M4 17h16" />
            </svg>
          </button>
        </div>
        <div class="topbar-center">
          <div class="topbar-title-block">
            <span class="topbar-owner">
              <template v-if="activeProjectName">
                <button
                  type="button"
                  class="topbar-owner-link"
                  :title="`打开项目 ${activeProjectName}`"
                  @click="router.push(`/projects/${activeConversation?.projectId ?? selectedProjectId}`)"
                >
                  {{ activeProjectName }}
                </button>
              </template>
              <template v-else>
                <span>普通对话</span>
              </template>
              <span class="topbar-owner-sep">/</span>
            </span>
            <span class="topbar-title" :title="activeTitle || '科研助手'">
              {{ activeTitle || '科研助手' }}
            </span>
          </div>
          <div class="topbar-model">
            <ModelPicker
              :model-value="selectedProfileId"
              :profiles="modelProfiles"
              :loading="loadingProfiles"
              :demo-mode="demoMode"
              :catalog="modelCatalog"
              :status="modelStatus"
              :error="modelStoreError"
              placement="bottom-end"
              @update:model-value="selectProfile"
              @update:demo-mode="handleDemoModeChange"
              @add="openProfileAdd"
              @manage="router.push('/settings/ai')"
              @set-default="handleSetDefaultModel"
              @retry="loadModelProfiles"
              @test="handleProfileTest"
              @edit="handleProfileEdit"
            />
          </div>
        </div>
        <div class="topbar-right">
          <button
            type="button"
            class="topbar-pill-btn"
            title="查看引用、证据与运行详情"
            @click="openSideDrawer('citations')"
          >
            资料与引用
          </button>
          <el-dropdown trigger="click" placement="bottom-end" @command="handlePageMoreCommand">
            <button type="button" class="topbar-icon-btn" title="更多操作" aria-label="更多操作">
              ⋯
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="rename" :disabled="activeId === null">
                  重命名会话
                </el-dropdown-item>
                <el-dropdown-item command="favorite" :disabled="activeId === null">
                  {{ activeConversation?.isFavorite === 1 ? '取消收藏' : '收藏会话' }}
                </el-dropdown-item>
                <el-dropdown-item command="run-details" :disabled="activeId === null">
                  查看运行详情
                </el-dropdown-item>
                <el-dropdown-item command="scope">查看资料范围</el-dropdown-item>
                <el-dropdown-item command="delete" divided :disabled="activeId === null">
                  删除会话
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>
      <header v-else class="chat-header">
        <div class="chat-header-title">
          <button
            v-if="!isDrawer"
            type="button"
            class="header-icon-button"
            :title="sidebarCollapsed ? '展开侧栏' : '收起侧栏'"
            @click="sidebarCollapsed = !sidebarCollapsed"
          >
            ☰
          </button>
          <div class="chat-title-block">
            <h2 class="chat-title">
              {{
                activeTitle ||
                (isDrawer && assistant.context.paperTitle
                  ? assistant.context.paperTitle
                  : 'AI 对话')
              }}
            </h2>
            <p class="chat-desc">
              {{
                isDrawer
                  ? hasPaperContext
                    ? '已绑定当前论文，可结合选中文本提问，回答会标注可跳转的证据。'
                    : '输入问题开始通用对话。'
                  : scopeMode === 'GENERAL'
                    ? '未选择项目时检索你的全部文献与已审核知识，也可直接通用提问。'
                    : '回答仅基于项目内已解析文献与已审核知识，并标注可跳转的证据。'
              }}
            </p>
          </div>
        </div>
        <div class="chat-header-actions">
          <template v-if="isDrawer">
            <el-button size="small" :loading="creating" @click="handleCreate">新对话</el-button>
            <el-dropdown
              v-if="conversations.length > 0"
              trigger="click"
              placement="bottom-end"
              @command="handleSwitchConversation"
            >
              <el-button size="small">切换会话</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item
                    v-for="conversation in conversations"
                    :key="conversation.id"
                    :command="conversation.id"
                  >
                    {{ conversation.title || '未命名会话' }}
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
            <el-button size="small" @click="handleOpenInAssistant">在科研助手中打开</el-button>
            <el-button size="small" type="primary" plain @click="handleExpandWindow">
              展开为主窗口
            </el-button>
            <button type="button" class="header-close-button" title="关闭" @click="handleCloseOverlay">
              ×
            </button>
          </template>
          <template v-else-if="mode === 'window'">
            <el-button size="small" @click="handleCollapseWindow">收起回抽屉</el-button>
            <el-button size="small" @click="sideCollapsed = !sideCollapsed">
              {{ sideCollapsed ? '展开右侧' : '收起右侧' }}
            </el-button>
            <button type="button" class="header-close-button" title="关闭" @click="handleCloseOverlay">
              ×
            </button>
          </template>
          <el-button
            v-else-if="mode === 'page'"
            size="small"
            @click="sideCollapsed = !sideCollapsed"
          >
            {{ sideCollapsed ? '展开右侧' : '收起右侧' }}
          </el-button>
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
          <el-button v-if="activeId !== null && mode === 'page'" size="small" @click="handleDeleteActive">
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

      <div ref="chatBody" class="chat-body" :class="{ 'is-page-body': isPage }" @scroll="updateStickToBottom">
        <div v-if="isPage && showWelcome" class="welcome">
          <h2 class="welcome-title">今天想研究什么？</h2>
          <p class="welcome-desc">连接项目文献、知识图谱与 AI 分析，帮助你探索科研问题。</p>
          <div class="welcome-grid">
            <button
              v-for="item in QUICK_PROMPTS"
              :key="item.title"
              type="button"
              class="welcome-card"
              data-feature="assistant.welcome-prompt"
              @click="useQuickPrompt(item.prompt)"
            >
              <span class="welcome-card-title">{{ item.title }}</span>
              <span class="welcome-card-desc">{{ item.desc }}</span>
            </button>
          </div>
        </div>
        <template v-else>
          <div v-if="loadingMessages" class="chat-loading">
            <LoadingSkeleton :rows="4" />
          </div>
          <el-empty
            v-else-if="activeId === null"
            :description="
              isDrawer && hasPaperContext
                ? '输入问题即可针对当前论文开始对话，系统会自动创建会话'
                : scopeMode === 'GENERAL' && !isDrawer
                  ? '未选择项目，将检索你的全部文献与知识；输入问题开始对话'
                  : '输入问题即可开始对话，系统会自动创建会话'
            "
            :image-size="72"
          />
          <el-empty
            v-else-if="messages.length === 0"
            description="还没有消息，输入问题开始对话"
            :image-size="72"
          />
          <div v-else class="message-list" :class="{ 'is-page-column': isPage }">
            <MessageBubble
              v-for="message in messages"
              :key="message.id"
              :message="message"
              :content="displayContent(message)"
              :citations="displayCitations(message)"
              :glossary-hits="message.id === lastAssistantId ? restatedHits : []"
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
        </template>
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

      <div class="chat-input" :class="{ 'is-page-input': isPage }">
        <div class="input-inner">
        <div v-if="contextAttachments.length > 0" class="context-attachments">
          <span
            v-for="item in contextAttachments"
            :key="item.key"
            class="context-attachment-chip"
            :title="item.sublabel"
          >
            <span class="context-attachment-type">{{ item.type === 'project' ? '项目' : '论文' }}</span>
            <span class="context-attachment-label">{{ item.label }}</span>
            <button
              type="button"
              class="context-attachment-remove"
              aria-label="移除参考资料"
              title="移除"
              @click="removeAttachment(item.key)"
            >
              ×
            </button>
          </span>
        </div>
        <div v-if="isPage" class="context-hint">
          <span class="context-hint-text" :title="contextHintText">{{ contextHintText }}</span>
          <button type="button" class="context-hint-action" @click="openMaterialsDrawer">
            调整范围
          </button>
        </div>
        <button
          v-if="isDrawer && selectionChipText"
          type="button"
          class="selection-chip"
          title="点击将选中文本填入输入框"
          @click="fillSelectedText"
        >
          <span class="selection-chip-text">{{ selectionChipText }}</span>
          <span class="selection-chip-hint">点击填入输入框</span>
        </button>
        <el-input
          ref="inputRef"
          v-model="input"
          type="textarea"
          :rows="isDrawer ? 2 : 3"
          maxlength="4000"
          show-word-limit
          resize="none"
          :disabled="running"
          :placeholder="
            isDrawer && hasPaperContext
              ? selectionChipText
                ? '针对选中文本提问，发送时会附带选区上下文'
                : '输入问题，针对当前论文提问'
              : activeId === null
                ? '输入问题开始新的对话，系统会自动创建会话'
                : scopeMode === 'GENERAL'
                  ? '输入问题，检索你的全部文献与知识'
                  : '输入问题，例如：总结项目文献的核心方法'
          "
          @keydown.enter.exact.prevent="handleSend"
        />
        <div class="input-actions">
          <div class="input-actions-left">
            <div v-if="contextPickerOpen" class="context-picker-backdrop" @click="contextPickerOpen = false"></div>
            <div class="context-add-wrap">
              <button
                type="button"
                class="context-add-btn"
                title="添加论文或项目到本轮对话上下文"
                aria-label="添加论文或项目"
                data-feature="assistant.context-add"
                @click.stop="toggleContextPicker"
              >
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true">
                  <path d="M12 5v14M5 12h14" />
                </svg>
              </button>
              <div v-if="contextPickerOpen" class="context-picker-popover" @click.stop>
              <div class="context-picker">
                <div class="context-picker-head">
                  <span>添加参考资料</span>
                  <span class="context-picker-count">已添加 {{ contextAttachments.length }} 项</span>
                </div>
                <div class="context-picker-tabs" role="tablist">
                  <button
                    type="button"
                    role="tab"
                    class="context-picker-tab"
                    :class="{ 'is-active': contextPickerTab === 'all' }"
                    :aria-selected="contextPickerTab === 'all'"
                    @click="contextPickerTab = 'all'"
                  >
                    全部
                  </button>
                  <button
                    type="button"
                    role="tab"
                    class="context-picker-tab"
                    :class="{ 'is-active': contextPickerTab === 'project' }"
                    :aria-selected="contextPickerTab === 'project'"
                    @click="contextPickerTab = 'project'"
                  >
                    项目
                  </button>
                  <button
                    type="button"
                    role="tab"
                    class="context-picker-tab"
                    :class="{ 'is-active': contextPickerTab === 'paper' }"
                    :aria-selected="contextPickerTab === 'paper'"
                    @click="contextPickerTab = 'paper'"
                  >
                    论文
                  </button>
                </div>
                <el-input
                  v-model="contextPickerKeyword"
                  size="small"
                  clearable
                  placeholder="搜索项目或论文"
                />
                <div class="context-picker-list">
                  <template v-if="contextPickerTab !== 'paper'">
                    <p class="context-picker-section-title">项目（{{ pickerProjects.length }}）</p>
                    <p v-if="pickerProjects.length === 0" class="context-picker-empty">
                      暂无可添加的项目
                    </p>
                    <button
                      v-for="project in pickerProjects"
                      :key="`picker-project-${project.id}`"
                      type="button"
                      class="context-picker-item"
                      :class="{ 'is-selected': attachmentSelected(`project-${project.id}`) }"
                      @click="toggleProjectAttachment(project)"
                    >
                      <span class="context-picker-item-main">
                        <span class="context-picker-item-title">{{ project.name }}</span>
                        <span class="context-picker-item-sub">项目</span>
                      </span>
                      <span class="context-picker-item-action">
                        {{ attachmentSelected(`project-${project.id}`) ? '已添加' : '添加' }}
                      </span>
                    </button>
                  </template>
                  <template v-if="contextPickerTab !== 'project'">
                    <p class="context-picker-section-title">论文（{{ pickerPapers.length }}）</p>
                    <p v-if="loadingGlobalPapers" class="context-picker-empty">正在加载论文…</p>
                    <p v-else-if="pickerPapers.length === 0" class="context-picker-empty">
                      暂无可添加的论文
                    </p>
                    <button
                      v-for="paper in pickerPapers"
                      :key="`picker-paper-${paper.id}`"
                      type="button"
                      class="context-picker-item"
                      :class="{ 'is-selected': attachmentSelected(`paper-${paper.id}`) }"
                      @click="togglePaperAttachment(paper)"
                    >
                      <span class="context-picker-item-main">
                        <span class="context-picker-item-title">
                          {{ paper.title || `文献 #${paper.id}` }}
                        </span>
                        <span class="context-picker-item-sub">
                          {{ [paper.authors?.[0], paper.publicationYear].filter(Boolean).join(' · ') || `文献 #${paper.id}` }}
                        </span>
                      </span>
                      <span class="context-picker-item-action">
                        {{ attachmentSelected(`paper-${paper.id}`) ? '已添加' : '添加' }}
                      </span>
                    </button>
                  </template>
                </div>
              </div>
              </div>
            </div>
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
      </div>
    </main>

    <aside v-if="!isDrawer" class="side-pane">
      <div v-if="isPage" class="drawer-head">
        <span class="drawer-head-title">资料与运行详情</span>
        <button
          type="button"
          class="header-icon-button"
          title="关闭资料抽屉"
          aria-label="关闭资料抽屉"
          @click="sideDrawerOpen = false"
        >
          ×
        </button>
      </div>
      <div class="side-sections">
        <section class="side-section" :class="{ 'is-open': sideSections.citations }">
          <button
            type="button"
            class="side-section-header"
            :aria-expanded="sideSections.citations"
            @click="toggleSideSection('citations')"
          >
            <span class="side-section-title">引用</span>
            <span class="side-section-meta">{{ sideCitations.length }}</span>
            <span class="side-section-arrow" aria-hidden="true">⌄</span>
          </button>
          <div v-show="sideSections.citations" class="side-section-body">
            <CitationPanel :citations="sideCitations" @jump="handleJump" />
          </div>
        </section>
        <section class="side-section" :class="{ 'is-open': sideSections.evidence }">
          <button
            type="button"
            class="side-section-header"
            data-feature="agent.graph-evidence"
            :aria-expanded="sideSections.evidence"
            @click="toggleSideSection('evidence')"
          >
            <span class="side-section-title">证据</span>
            <span class="side-section-meta">{{ evidenceCount }}</span>
            <span class="side-section-arrow" aria-hidden="true">⌄</span>
          </button>
          <div v-show="sideSections.evidence" class="side-section-body">
            <GraphEvidencePanel :evidence="evidenceView" @open="handleEvidenceOpen" />
          </div>
        </section>
        <section class="side-section" :class="{ 'is-open': sideSections.agent }">
          <button
            type="button"
            class="side-section-header"
            :aria-expanded="sideSections.agent"
            @click="toggleSideSection('agent')"
          >
            <span class="side-section-title">Agent</span>
            <span class="side-section-meta">{{ traceStatus ? traceStatus : '—' }}</span>
            <span class="side-section-arrow" aria-hidden="true">⌄</span>
          </button>
          <div v-show="sideSections.agent" class="side-section-body">
            <AgentTracePanel
              :status="traceStatus"
              :stage="traceStage"
              :tools="traceTools"
              :planner="planView?.planner ?? ''"
              :degraded="planView?.degraded ?? false"
              :steps="planView?.steps ?? []"
            />
          </div>
        </section>
        <section class="side-section" :class="{ 'is-open': sideSections.glossary }">
          <button
            type="button"
            class="side-section-header"
            :aria-expanded="sideSections.glossary"
            @click="toggleSideSection('glossary')"
          >
            <span class="side-section-title">术语</span>
            <span class="side-section-meta">{{ restatedHits.length }}</span>
            <span class="side-section-arrow" aria-hidden="true">⌄</span>
          </button>
          <div v-show="sideSections.glossary" class="side-section-body">
            <GlossaryPanel :project-id="glossaryProjectId" :restated="restatedHits" />
          </div>
        </section>
        <section class="side-section" :class="{ 'is-open': sideSections.run }">
          <button
            type="button"
            class="side-section-header"
            :aria-expanded="sideSections.run"
            @click="toggleSideSection('run')"
          >
            <span class="side-section-title">运行详情</span>
            <span class="side-section-meta">{{ usageText ? '模型与用量' : '—' }}</span>
            <span class="side-section-arrow" aria-hidden="true">⌄</span>
          </button>
          <div v-show="sideSections.run" class="side-section-body">
            <dl class="run-detail">
              <div class="run-row">
                <dt>当前模型</dt>
                <dd>{{ currentModelName }}</dd>
              </div>
              <div class="run-row">
                <dt>调用模式</dt>
                <dd>{{ demoMode ? '离线演示（不调用真实模型）' : '真实调用' }}</dd>
              </div>
              <div class="run-row">
                <dt>用量与费用</dt>
                <dd>{{ usageText || '暂无运行记录' }}</dd>
              </div>
              <div class="run-row">
                <dt>运行耗时</dt>
                <dd>{{ runDurationSeconds !== null ? `${runDurationSeconds} 秒` : '—' }}</dd>
              </div>
              <div class="run-row">
                <dt>运行状态</dt>
                <dd>{{ traceStatus || '—' }}</dd>
              </div>
              <div class="run-row">
                <dt>资料范围</dt>
                <dd>{{ contextHintText }}</dd>
              </div>
            </dl>
          </div>
        </section>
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

    <el-dialog
      v-model="moveDialogVisible"
      title="移动对话到项目"
      width="420px"
      append-to-body
    >
      <p class="move-dialog-tip">
        移动对话只会改变对话的项目归属，不会自动替换历史回答中的论文引用。科研资料范围需要根据目标项目重新确认。
      </p>
      <el-select
        v-model="moveTargetProjectId"
        class="move-dialog-select"
        filterable
        placeholder="请选择目标项目"
      >
        <el-option
          v-for="project in projects"
          :key="project.id"
          :label="project.name"
          :value="project.id"
        />
      </el-select>
      <template #footer>
        <el-button @click="moveDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="moveSaving" @click="confirmMoveProject">
          确认移动
        </el-button>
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
  grid-template-columns: 260px minmax(0, 1fr) 300px;
  height: calc(100vh - var(--layout-header-height) - var(--space-6) * 2);
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.chat-workspace.is-window {
  height: 100%;
  border: none;
  border-radius: 0;
}

.chat-workspace.is-drawer {
  display: flex;
  flex-direction: column;
  height: 100%;
  border: none;
  border-radius: 0;
}

.chat-workspace.is-drawer .chat-pane {
  flex: 1;
  min-height: 0;
}

.chat-workspace.is-sidebar-collapsed {
  grid-template-columns: 0 minmax(0, 1fr) 300px;
}

.chat-workspace.is-sidebar-collapsed .conversation-pane {
  overflow: hidden;
  border-right: none;
  opacity: 0;
  pointer-events: none;
}

.chat-workspace.is-side-collapsed {
  grid-template-columns: 260px minmax(0, 1fr) 0;
}

.chat-workspace.is-sidebar-collapsed.is-side-collapsed {
  grid-template-columns: 0 minmax(0, 1fr) 0;
}

.chat-workspace.is-side-collapsed .side-pane {
  overflow: hidden;
  border-left: none;
  opacity: 0;
  pointer-events: none;
}

.sidebar-scope {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.scope-label {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.scope-select {
  width: 100%;
}

.paper-section {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.paper-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.paper-count {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.paper-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  max-height: 150px;
  margin: 0;
  padding: 0;
  overflow-y: auto;
  list-style: none;
}

.paper-item {
  width: 100%;
  padding: var(--space-1) var(--space-2);
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  text-align: left;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
  background: none;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
}

.paper-item:hover {
  background-color: var(--color-bg-page);
}

.paper-item.is-active {
  color: var(--color-primary);
  background-color: var(--color-bg-page);
  border-color: var(--color-primary);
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

.chat-header-title {
  display: flex;
  flex: 1;
  align-items: flex-start;
  gap: var(--space-2);
  min-width: 0;
}

.chat-title-block {
  flex: 1;
  min-width: 0;
}

.header-icon-button,
.header-close-button {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  padding: 0;
  font-size: var(--font-size-lg);
  line-height: 1;
  color: var(--color-text-secondary);
  cursor: pointer;
  background: none;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.header-icon-button:hover,
.header-close-button:hover {
  color: var(--color-text-primary);
  border-color: var(--color-border-strong);
}

.chat-header-actions {
  display: flex;
  flex: none;
  align-items: center;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-2);
  max-width: 55%;
}

.selection-chip {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  margin-bottom: var(--space-2);
  padding: var(--space-1) var(--space-2);
  text-align: left;
  cursor: pointer;
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.selection-chip-text {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.selection-chip-hint {
  flex: none;
  font-size: var(--font-size-xs);
  color: var(--color-primary);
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
  overflow: hidden;
  font-size: var(--font-size-lg);
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.chat-desc {
  margin: var(--space-1) 0 0;
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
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

.side-sections {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

.side-section {
  border-bottom: 1px solid var(--color-border);
}

.side-section-header {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  padding: var(--space-2) var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  text-align: left;
  cursor: pointer;
  background: none;
  border: none;
}

.side-section-header:hover {
  background-color: var(--color-bg-page);
}

.side-section.is-open .side-section-header {
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.side-section-title {
  flex: none;
}

.side-section-meta {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.side-section-arrow {
  flex: none;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  transition: transform var(--duration-fast) var(--ease-standard);
}

.side-section.is-open .side-section-arrow {
  transform: rotate(180deg);
}

.side-section-body {
  max-height: 50vh;
  overflow-y: auto;
  border-top: 1px solid var(--color-border);
}

/* ---------- 科研助手页面：参考 ChatGPT 的沉浸式居中对话布局 ---------- */
.chat-workspace.is-page {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border: none;
  border-radius: 0;
}

.is-page .chat-pane {
  flex: 1;
  width: 100%;
  min-height: 0;
  background-color: var(--color-bg-surface);
}

.page-topbar {
  display: grid;
  flex: none;
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  align-items: center;
  gap: var(--space-3);
  height: 52px;
  padding: 0 var(--space-4);
  background-color: var(--color-bg-surface);
}

.topbar-left {
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: var(--space-2);
  min-width: 0;
}

.topbar-center {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-2);
  min-width: 0;
}

.topbar-title {
  max-width: 320px;
  min-width: 0;
  overflow: hidden;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.topbar-right {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-2);
  min-width: 0;
}

.topbar-icon-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  padding: 0;
  font-size: var(--font-size-lg);
  line-height: 1;
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-md);
  transition:
    color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.topbar-icon-btn:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
}

.topbar-icon-btn svg {
  width: 17px;
  height: 17px;
}

.topbar-pill-btn {
  padding: 4px 10px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
  transition:
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.topbar-pill-btn:hover {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.topbar-model :deep(.model-trigger) {
  max-width: 190px;
  height: 28px;
  padding: 0 8px;
  font-size: var(--font-size-xs);
  border-color: var(--color-border);
}

/* 覆盖式抽屉：默认关闭，不挤压对话区 */
.page-drawer-backdrop {
  position: absolute;
  inset: 0;
  z-index: 15;
  background-color: rgba(41, 53, 72, 0.18);
}

.is-page .conversation-pane {
  position: absolute;
  top: 0;
  bottom: 0;
  left: 0;
  z-index: 20;
  width: 292px;
  max-width: 86vw;
  background-color: var(--color-bg-surface);
  border-right: 1px solid var(--color-border);
  box-shadow: var(--shadow-lg);
  transform: translateX(-102%);
  pointer-events: none;
  transition: transform var(--duration-base) var(--ease-out);
}

.is-page.is-left-open .conversation-pane {
  pointer-events: auto;
  transform: translateX(0);
}

.is-page .side-pane {
  position: absolute;
  top: 0;
  right: 0;
  bottom: 0;
  z-index: 20;
  width: 360px;
  max-width: 92vw;
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border-left: 1px solid var(--color-border);
  box-shadow: var(--shadow-lg);
  transform: translateX(102%);
  pointer-events: none;
  transition: transform var(--duration-base) var(--ease-out);
}

.is-page.is-right-open .side-pane {
  pointer-events: auto;
  transform: translateX(0);
}

.drawer-head {
  display: flex;
  flex: none;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--color-border);
}

.drawer-head-title {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.sidebar-tabs {
  display: flex;
  flex: none;
  gap: 2px;
  padding: var(--space-2) var(--space-3) 0;
  border-bottom: 1px solid var(--color-border);
}

.sidebar-tab {
  flex: 1;
  padding: 6px 8px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-bottom: 2px solid transparent;
  transition:
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.sidebar-tab.is-active {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
  border-bottom-color: var(--color-primary);
}

.materials-pane,
.conversations-pane {
  display: flex;
  flex-direction: column;
}

.conversations-pane {
  flex: 1;
  min-height: 0;
}

.is-page .materials-pane {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

.drawer-head-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.drawer-head-link {
  padding: 3px 8px;
  font-family: inherit;
  font-size: var(--font-size-2xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.drawer-head-link:hover {
  color: var(--color-primary);
  border-color: var(--color-primary-light-5);
}

/* ---------- 左侧历史对话栏（项目工作区 + 普通对话 + 已归档） ---------- */
.workspace-pane {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
}

.workspace-search-row {
  flex: none;
  padding: var(--space-3) var(--space-3) var(--space-2);
}

.workspace-new-btn {
  display: flex;
  flex: none;
  align-items: center;
  gap: 8px;
  margin: 0 var(--space-3) var(--space-2);
  padding: 8px 10px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  color: var(--color-primary);
  cursor: pointer;
  background-color: var(--color-primary-soft);
  border: none;
  border-radius: var(--radius-md);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.workspace-new-btn:hover {
  background-color: var(--color-primary-light-5);
}

.workspace-new-btn:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.workspace-new-btn svg {
  width: 14px;
  height: 14px;
}

.workspace-scroll {
  flex: 1;
  min-height: 0;
  padding: 0 var(--space-2) var(--space-4);
  overflow-y: auto;
  overflow-x: hidden;
}

.workspace-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  padding: 8px 6px 4px;
}

.workspace-section-label {
  margin: 8px 6px 4px;
  font-size: var(--font-size-2xs);
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.04em;
  color: var(--color-text-tertiary);
}

.workspace-section-head .workspace-section-label {
  margin: 0;
}

.workspace-section-add,
.workspace-icon-btn {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  font-family: inherit;
  font-size: 14px;
  line-height: 1;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
}

.workspace-section-add:hover,
.workspace-icon-btn:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-surface);
}

.project-folder {
  margin-bottom: 2px;
}

.project-folder-row {
  display: flex;
  align-items: center;
  gap: 2px;
  border-radius: var(--radius-md);
}

.project-folder-row:hover,
.project-folder-row.is-active {
  background-color: var(--color-bg-subtle);
}

.project-folder-toggle {
  display: flex;
  flex: 1;
  align-items: center;
  gap: 7px;
  min-width: 0;
  padding: 7px 6px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
  text-align: left;
  cursor: pointer;
  background: transparent;
  border: none;
}

.project-folder-toggle svg {
  flex: none;
  width: 15px;
  height: 15px;
  color: var(--color-text-tertiary);
}

.project-folder-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.project-folder-count {
  flex: none;
  font-family: var(--font-family-mono);
  font-size: 10px;
  font-weight: 400;
  color: var(--color-text-tertiary);
}

.project-folder-actions {
  display: none;
  flex: none;
  align-items: center;
  gap: 1px;
  padding-right: 4px;
}

.project-folder-row:hover .project-folder-actions,
.project-folder-row:focus-within .project-folder-actions {
  display: inline-flex;
}

.project-folder-children {
  padding-left: 16px;
  margin-left: 8px;
  border-left: 1px solid var(--color-border);
}

.project-empty-hint,
.search-hint {
  padding: 4px 10px;
}

.search-project-group {
  margin-bottom: 4px;
}

.search-project-name {
  display: flex;
  align-items: center;
  gap: 7px;
  min-width: 0;
  padding: 6px 8px;
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
}

.search-project-name svg {
  flex: none;
  width: 14px;
  height: 14px;
  color: var(--color-text-tertiary);
}

.search-project-name span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.archived-head {
  margin-top: 8px;
  border-top: 1px solid var(--color-border);
  padding-top: 8px;
}

.archived-toggle {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 2px 6px;
  font-family: inherit;
  font-size: var(--font-size-2xs);
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.04em;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: transparent;
  border: none;
}

.archived-toggle:hover {
  color: var(--color-text-primary);
}

.archived-toggle svg {
  width: 14px;
  height: 14px;
}

.archived-list {
  padding-left: 4px;
}

.topbar-title-block {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 1px;
  min-width: 0;
}

.topbar-owner {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  max-width: 100%;
  font-size: 10px;
  line-height: 1.2;
  color: var(--color-text-tertiary);
  white-space: nowrap;
}

.topbar-owner-link {
  max-width: 160px;
  padding: 0;
  overflow: hidden;
  font-family: inherit;
  font-size: 10px;
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
  background: transparent;
  border: none;
}

.topbar-owner-link:hover {
  color: var(--color-primary);
  text-decoration: underline;
}

.topbar-owner-sep {
  color: var(--color-border);
}

.move-dialog-tip {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-secondary);
}

.move-dialog-select {
  width: 100%;
}

/* 中央消息区：居中限制宽度，仅消息列表滚动 */
.is-page .chat-body {
  padding: 20px var(--space-6) 12px;
}

.is-page .chat-body.is-page-body {
  display: flex;
  flex-direction: column;
}

.message-list.is-page-column {
  width: 100%;
  max-width: 820px;
  gap: 22px;
  margin: 0 auto;
}

/* 新会话欢迎页 */
.welcome {
  width: 100%;
  max-width: 820px;
  padding: var(--space-4) 0;
  margin: auto;
  text-align: center;
}

.welcome-title {
  margin: 0 0 var(--space-2);
  font-family: var(--font-family-display);
  font-size: 28px;
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.welcome-desc {
  margin: 0 0 var(--space-6);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.welcome-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-3);
  text-align: left;
}

.welcome-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 14px 16px;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.welcome-card:hover {
  background-color: var(--color-bg-subtle);
  border-color: var(--color-primary-light-5);
}

.welcome-card-title {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.welcome-card-desc {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

/* 底部输入区：与消息列同宽居中 */
.is-page .chat-input {
  padding: 10px var(--space-6) 16px;
  background-color: var(--color-bg-surface);
  border-top: none;
}

.is-page .input-inner {
  width: 100%;
  max-width: 820px;
  margin: 0 auto;
}

.is-page .chat-input :deep(.el-textarea__inner) {
  min-height: 76px !important;
  padding: 12px 14px;
  font-size: var(--font-size-base);
  line-height: 1.6;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: 16px;
  box-shadow: var(--shadow-xs);
}

.is-page .chat-input :deep(.el-textarea__inner:focus) {
  border-color: var(--color-primary-light-5);
  box-shadow: 0 0 0 2px var(--color-primary-soft);
}

.context-hint {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  margin-bottom: 8px;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.context-hint-text {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.context-hint-action {
  flex: none;
  padding: 0;
  font-family: inherit;
  font-size: var(--font-size-2xs);
  color: var(--color-primary);
  cursor: pointer;
  background: none;
  border: none;
}

.context-hint-action:hover {
  text-decoration: underline;
}

/* 输入框「+」添加论文/项目到本轮上下文 */
.context-add-btn {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  padding: 0;
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: 50%;
  transition:
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.context-add-btn:hover {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.context-add-btn svg {
  width: 16px;
  height: 16px;
}

.context-attachments {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 8px;
}

.context-attachment-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  max-width: 260px;
  padding: 2px 6px 2px 8px;
  font-size: var(--font-size-2xs);
  color: var(--color-text-secondary);
  background-color: var(--color-primary-soft);
  border: 1px solid var(--color-primary-light-7);
  border-radius: var(--radius-pill);
}

.context-attachment-type {
  flex: none;
  color: var(--color-primary);
  font-weight: var(--font-weight-medium);
}

.context-attachment-label {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.context-attachment-remove {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 16px;
  height: 16px;
  padding: 0;
  font-size: 12px;
  line-height: 1;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: 50%;
}

.context-attachment-remove:hover {
  color: var(--color-danger);
  background-color: var(--color-bg-surface);
}

.context-add-wrap {
  position: relative;
  display: inline-flex;
  flex: none;
}

.context-picker-backdrop {
  position: fixed;
  inset: 0;
  z-index: 2998;
}

.context-picker-popover {
  position: absolute;
  bottom: calc(100% + 10px);
  left: 0;
  z-index: 3000;
  width: 380px;
  max-width: min(380px, calc(100vw - 48px));
  max-height: min(460px, calc(100vh - 160px));
  padding: var(--space-3);
  overflow-y: auto;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
}

.context-picker {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.context-picker-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.context-picker-count {
  font-size: var(--font-size-2xs);
  font-weight: 400;
  color: var(--color-text-tertiary);
}

.context-picker-tabs {
  display: flex;
  gap: 2px;
  padding: 2px;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.context-picker-tab {
  flex: 1;
  padding: 4px 8px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
}

.context-picker-tab.is-active {
  color: var(--color-text-primary);
  background-color: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
}

.context-picker-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  max-height: 280px;
  overflow-y: auto;
}

.context-picker-section-title {
  margin: 4px 0 2px;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.context-picker-empty {
  margin: 0;
  padding: var(--space-3) 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  text-align: center;
}

.context-picker-item {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  padding: 6px 8px;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background: transparent;
  border: 1px solid transparent;
  border-radius: var(--radius-md);
}

.context-picker-item:hover {
  background-color: var(--color-bg-subtle);
}

.context-picker-item.is-selected {
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-7);
}

.context-picker-item-main {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.context-picker-item-title {
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.context-picker-item-sub {
  overflow: hidden;
  font-size: 10px;
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.context-picker-item-action {
  flex: none;
  font-size: var(--font-size-2xs);
  color: var(--color-primary);
}

/* 右侧运行详情 */
.run-detail {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  margin: 0;
}

.run-row {
  display: flex;
  gap: var(--space-3);
  font-size: var(--font-size-xs);
  line-height: 1.6;
}

.run-row dt {
  flex: none;
  width: 72px;
  color: var(--color-text-tertiary);
}

.run-row dd {
  min-width: 0;
  margin: 0;
  color: var(--color-text-primary);
  word-break: break-word;
}

@media (max-width: 1080px) {
  .chat-workspace:not(.is-drawer) {
    grid-template-columns: 210px minmax(0, 1fr) 250px;
  }

  .chat-workspace:not(.is-drawer).is-sidebar-collapsed {
    grid-template-columns: 0 minmax(0, 1fr) 250px;
  }

  .chat-workspace:not(.is-drawer).is-side-collapsed {
    grid-template-columns: 210px minmax(0, 1fr) 0;
  }

  .chat-workspace:not(.is-drawer).is-sidebar-collapsed.is-side-collapsed {
    grid-template-columns: 0 minmax(0, 1fr) 0;
  }
}

@media (max-width: 900px) {
  .welcome-grid {
    grid-template-columns: 1fr;
  }

  .is-page .chat-body {
    padding: 16px var(--space-4) 10px;
  }

  .is-page .chat-input {
    padding: 8px var(--space-4) 12px;
  }

  .is-page .conversation-pane {
    width: min(300px, 88vw);
  }

  .is-page .side-pane {
    width: min(360px, 92vw);
  }

  .topbar-model {
    display: none;
  }
}

@media (max-width: 768px) {
  .chat-workspace.is-window {
    grid-template-columns: minmax(0, 1fr);
  }

  .chat-workspace.is-window .conversation-pane,
  .chat-workspace.is-window .side-pane {
    display: none;
  }
}
</style>
