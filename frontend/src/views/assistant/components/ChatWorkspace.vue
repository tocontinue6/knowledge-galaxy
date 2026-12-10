<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchProjects } from '@/api/project'
import {
  createConversation,
  deleteConversation,
  fetchConversationCategories,
  fetchConversations,
  fetchMessages,
  regenerateMessage,
  saveAnswerAsKnowledge,
  sendMessage,
  updateConversation,
  type ConversationQuery,
} from '@/api/conversation'
import { cancelAgentRun, confirmAgentRun, fetchAgentRun } from '@/api/agent'
import { fetchModelProfiles } from '@/api/modelProfile'
import { isApiError } from '@/request/error'
import { useChatRun } from '@/composables/useChatRun'
import { AGENT_FEATURES } from '@/config/features'
import type {
  AgentRunDetail,
  ChatMessage,
  CitationItem,
  ConversationItem,
  GlossaryHit,
  ToolCallView,
} from '@/types/assistant'
import type { ModelProfile } from '@/types/modelProfile'
import ModelPicker from '@/components/model/ModelPicker.vue'
import ModelProfileDialog from '@/components/model/ModelProfileDialog.vue'
import type { Project } from '@/types/project'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import MessageBubble from './MessageBubble.vue'
import CitationPanel from './CitationPanel.vue'
import AgentTracePanel from './AgentTracePanel.vue'
import GlossaryPanel from './GlossaryPanel.vue'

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
const loadingList = ref(false)
const loadingMessages = ref(false)
const sending = ref(false)
const stopping = ref(false)
const confirming = ref(false)
const errorMessage = ref('')
const input = ref('')
const sideTab = ref<'citations' | 'agent' | 'glossary'>('citations')
const chatBody = ref<HTMLElement | null>(null)

/** 模型切换：0 表示平台默认；其余为用户 BYOK 档案 */
const modelProfiles = ref<ModelProfile[]>([])
const selectedProfileId = ref(0)
const loadingProfiles = ref(false)
/** 模型快速添加弹窗：与 AI 设置页共用同一表单组件 */
const profileDialogVisible = ref(false)

/** 会话面板筛选条件，全部由服务端过滤与排序 */
const keyword = ref('')
const favoriteOnly = ref(false)
const categoryFilter = ref<string | null>(null)
const categories = ref<string[]>([])
let keywordTimer: number | undefined

const createVisible = ref(false)
const createTitle = ref('')
const createProjectId = ref<number | null>(null)
const projects = ref<Project[]>([])
const creating = ref(false)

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
/** 术语表按项目隔离：工作台传入项目，否则取当前会话绑定的项目 */
const glossaryProjectId = computed<number | null>(() => {
  if (props.projectId !== undefined) {
    return props.projectId
  }
  return conversations.value.find((item) => item.id === activeId.value)?.projectId ?? null
})
/** 本次回答被重述的术语：流式中用事件数据，结束后用运行详情 */
const restatedHits = computed<GlossaryHit[]>(() => {
  if (running.value && chatRun.glossaryHits.value.length > 0) {
    return chatRun.glossaryHits.value
  }
  return currentRun.value?.glossaryHits ?? []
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
const canSend = computed(
  () => activeId.value !== null && input.value.trim().length > 0 && !sending.value && !running.value,
)
const usageText = computed(() => {
  const usage = currentRun.value?.usage
  if (!usage) {
    return ''
  }
  const total = (usage.promptTokens ?? 0) + (usage.completionTokens ?? 0)
  const yuan = ((usage.costMicros ?? 0) / 1_000_000).toFixed(4)
  const source = usage.billSource === 'BYOK' ? 'BYOK' : '平台额度'
  return `${source} · ${total} tokens · ¥${yuan}`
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

/** 列表查询条件：搜索/收藏/分类都交给服务端，前端只透传 */
function conversationQuery(): ConversationQuery {
  return {
    projectId: props.projectId,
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
  chatRun.reset()
  activeId.value = conversationId
  emit('select-conversation', conversationId)
  await loadMessages(conversationId)
}

async function loadMessages(conversationId: number): Promise<void> {
  loadingMessages.value = true
  errorMessage.value = ''
  try {
    const result = await fetchMessages(conversationId)
    messages.value = result.records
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

async function handleSend(): Promise<void> {
  if (!canSend.value || activeId.value === null) {
    return
  }
  const content = input.value.trim()
  input.value = ''
  sending.value = true
  errorMessage.value = ''
  try {
    await sendMessage(activeId.value, content, selectedProfileId.value || null)
    await loadMessages(activeId.value)
    await loadConversationsQuiet()
  } catch (error) {
    input.value = content
    errorMessage.value = messageOf(error, '发送失败，请稍后重试')
  } finally {
    sending.value = false
  }
}

/** 模型档案只加载当前用户可见项；默认选中用户标记的默认档案 */
async function loadModelProfiles(): Promise<void> {
  loadingProfiles.value = true
  try {
    modelProfiles.value = await fetchModelProfiles()
    const preferred = modelProfiles.value.find((profile) => profile.isDefault)
    if (preferred) {
      selectedProfileId.value = preferred.id
    }
  } catch {
    modelProfiles.value = []
  } finally {
    loadingProfiles.value = false
  }
}

function handleProfileChange(): void {
  if (messages.value.length > 0) {
    ElMessage.info('已切换模型，下一次提问将使用新模型（历史上下文会重新发送）')
  }
}

/** 模型面板选中：同一模型不重复提示 */
function selectProfile(id: number): void {
  if (id === selectedProfileId.value) {
    return
  }
  selectedProfileId.value = id
  handleProfileChange()
}

/** 新模型添加成功后刷新列表并立即切换到该模型 */
async function handleProfileSaved(saved: ModelProfile): Promise<void> {
  await loadModelProfiles()
  selectedProfileId.value = saved.id
  handleProfileChange()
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

function openCreate(): void {
  createTitle.value = ''
  createProjectId.value = props.projectId ?? null
  createVisible.value = true
  if (props.projectId === undefined) {
    void loadProjects()
  }
}

async function loadProjects(): Promise<void> {
  try {
    const result = await fetchProjects({ pageNum: 1, pageSize: 100 })
    projects.value = result.records
  } catch {
    projects.value = []
  }
}

async function handleCreate(): Promise<void> {
  const projectId = props.projectId ?? createProjectId.value
  if (props.projectId === undefined && !projectId) {
    ElMessage.warning('请选择会话所属项目，AI 才能检索项目资料')
    return
  }
  creating.value = true
  try {
    const conversation = await createConversation({
      projectId: projectId ?? null,
      title: createTitle.value.trim() || undefined,
    })
    createVisible.value = false
    await loadConversations()
    chatRun.reset()
    activeId.value = conversation.id
    activeTitle.value = conversation.title
    emit('select-conversation', conversation.id)
    await loadMessages(conversation.id)
  } catch (error) {
    ElMessage.error(messageOf(error, '新建会话失败'))
  } finally {
    creating.value = false
  }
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

watch(
  () => chatRun.running.value,
  (value) => {
    if (!value && chatRun.runId.value !== null) {
      void refreshRunState()
    }
  },
)

watch(
  () => chatRun.content.value,
  () => scrollToBottom(),
)

watch(
  () => props.conversationId,
  (value) => {
    if (value !== undefined && value !== activeId.value) {
      activeTitle.value = conversations.value.find((item) => item.id === value)?.title ?? null
      chatRun.reset()
      activeId.value = value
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

onBeforeUnmount(() => {
  window.clearTimeout(keywordTimer)
})

onMounted(async () => {
  void loadModelProfiles()
  void loadCategories()
  await loadConversations()
  if (activeId.value !== null) {
    await loadMessages(activeId.value)
    return
  }
  if (props.projectId !== undefined && conversations.value.length > 0) {
    await selectConversation(conversations.value[0].id)
  }
})
</script>

<template>
  <section class="chat-workspace">
    <aside class="conversation-pane">
      <div class="pane-header">
        <span class="pane-title">会话</span>
        <el-button size="small" type="primary" @click="openCreate">新建</el-button>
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
        {{ keyword || favoriteOnly || categoryFilter ? '没有符合条件的会话' : '暂无会话，点击「新建」开始' }}
      </p>
      <ul v-else class="conversation-list">
        <li
          v-for="conversation in conversations"
          :key="conversation.id"
          class="conversation-row"
        >
          <button
            type="button"
            class="conversation-item"
            :class="{ 'is-active': conversation.id === activeId }"
            @click="selectConversation(conversation.id)"
          >
            <span class="conversation-line">
              <span v-if="conversation.isPinned === 1" class="conversation-pin">置顶</span>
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
            <el-dropdown
              trigger="click"
              placement="bottom-end"
              @command="handleConversationCommand(conversation, $event)"
            >
              <button type="button" class="conversation-more" aria-label="会话操作">⋯</button>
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
          v-if="activeId === null"
          description="选择左侧会话，或新建一个会话开始提问"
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
            :is-last-assistant="message.id === lastAssistantId"
            :streaming="isStreaming(message)"
            :stage-label="stageLabel"
            @regenerate="handleRegenerate"
            @save="handleSave"
            @jump="handleJump"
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

      <div class="chat-input">
        <el-input
          v-model="input"
          type="textarea"
          :rows="3"
          maxlength="4000"
          show-word-limit
          resize="none"
          :disabled="activeId === null || running"
          placeholder="输入问题，例如：总结项目文献的核心方法"
          @keydown.enter.exact.prevent="handleSend"
        />
        <div class="input-actions">
          <div class="input-actions-left">
            <ModelPicker
              :model-value="selectedProfileId"
              :profiles="modelProfiles"
              :loading="loadingProfiles"
              @update:model-value="selectProfile"
              @add="profileDialogVisible = true"
              @manage="router.push('/settings/ai')"
            />
            <span class="input-hint">Enter 发送，Shift + Enter 换行</span>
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
        />
        <GlossaryPanel
          v-else
          :project-id="glossaryProjectId"
          :restated="restatedHits"
        />
      </div>
    </aside>

    <el-dialog v-model="createVisible" title="新建会话" width="460px" :close-on-click-modal="false">
      <el-form label-width="72px">
        <el-form-item v-if="projectId === undefined" label="所属项目">
          <el-select v-model="createProjectId" filterable placeholder="选择项目后才能检索资料">
            <el-option
              v-for="project in projects"
              :key="project.id"
              :label="project.name"
              :value="project.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="会话标题">
          <el-input v-model="createTitle" maxlength="60" placeholder="可留空，默认使用首条提问" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="handleCreate">创建</el-button>
      </template>
    </el-dialog>

    <ModelProfileDialog v-model="profileDialogVisible" @saved="handleProfileSaved" />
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
  padding: var(--space-2) var(--space-7) var(--space-2) var(--space-2);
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

.conversation-pin {
  flex: none;
  padding: 0 var(--space-1);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-sm);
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
  top: var(--space-1);
  right: var(--space-1);
  opacity: 0.35;
  transition: opacity var(--duration-fast) var(--ease-standard);
}

.conversation-row:hover .conversation-actions,
.conversation-actions:focus-within {
  opacity: 1;
}

.conversation-more {
  padding: 0 var(--space-1);
  font-size: var(--font-size-sm);
  line-height: 1;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: none;
  border: none;
}

.conversation-more:hover {
  color: var(--color-text-primary);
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
  align-items: center;
  gap: var(--space-3);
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
