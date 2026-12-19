<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  acceptMemoryCandidate,
  deleteMemory,
  disableMemory,
  enableMemory,
  fetchMemories,
  fetchMemoryCandidates,
  fetchMemoryFeedbacks,
  rejectMemoryCandidate,
} from '@/api/memory'
import { fetchProjects } from '@/api/project'
import { isApiError } from '@/request/error'
import { AGENT_FEATURES } from '@/config/features'
import { formatDateTime } from '@/utils/format'
import type {
  MemoryCandidate,
  MemoryFeedback,
  MemoryFeedbackAction,
  MemoryProjectOption,
  MemoryScope,
  MemorySourceType,
  MemoryType,
  UserMemory,
} from '@/types/memory'
import StateWrapper from '@/components/common/StateWrapper.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import MemoryFormDialog from './MemoryFormDialog.vue'

/**
 * 个人记忆区块（AI 设置页内）：已生效记忆与待确认候选两个列表。
 * 支持新增、编辑、启停、删除、查看变更历史，候选确认前可修改内容，拒绝与删除二次确认。
 */
const loading = ref(true)
const errorMessage = ref('')
const memories = ref<UserMemory[]>([])
const candidates = ref<MemoryCandidate[]>([])
const projects = ref<MemoryProjectOption[]>([])
const typeFilter = ref<MemoryType | ''>('')
const busyId = ref<number | null>(null)
const candidateBusyId = ref<number | null>(null)

const dialogVisible = ref(false)
const editingMemory = ref<UserMemory | null>(null)

const historyVisible = ref(false)
const historyLoading = ref(false)
const historyTarget = ref<UserMemory | null>(null)
const historyRows = ref<MemoryFeedback[]>([])

const TYPE_LABELS: Record<MemoryType, string> = {
  ANSWER_PREFERENCE: '回答偏好',
  RESEARCH_PREFERENCE: '科研偏好',
  BEHAVIOR_RULE: '行为规则',
  PROJECT_CONTEXT: '项目上下文',
}

const SOURCE_LABELS: Record<MemorySourceType, string> = {
  MANUAL: '手动新增',
  CANDIDATE: '候选确认',
  FEEDBACK: '反馈提炼',
}

const CANDIDATE_SOURCE_LABELS: Record<string, string> = {
  CHAT: '对话',
  FEEDBACK: '回答反馈',
  CORRECTION: '知识纠错',
}

const TASK_TYPE_LABELS: Record<string, string> = {
  QA: '科研问答',
  SUMMARIZE: '全文总结',
  TRANSLATE: '全文翻译',
  SELECTION_ASK: '选区提问',
  COLLECT_LINKS: '收集链接',
  LITERATURE_ANALYSIS: '文献分析',
  COMPARE: '文献对比',
  KNOWLEDGE_WRITE: '知识写入',
  TASK_STATUS: '任务状态',
}

const ACTION_LABELS: Record<MemoryFeedbackAction, string> = {
  CONFIRM: '确认生效',
  EDIT: '编辑',
  REJECT: '拒绝',
  DISABLE: '停用',
  ENABLE: '启用',
  DELETE: '删除',
  USE: '使用',
}

const filteredMemories = computed(() =>
  typeFilter.value
    ? memories.value.filter((item) => item.memoryType === typeFilter.value)
    : memories.value,
)

const projectNameMap = computed(() => {
  const map = new Map<number, string>()
  projects.value.forEach((project) => map.set(project.id, project.name))
  return map
})

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function typeLabel(type: MemoryType): string {
  return TYPE_LABELS[type] ?? type
}

function sourceLabel(sourceType: string): string {
  return SOURCE_LABELS[sourceType as MemorySourceType] ?? sourceType
}

function actionLabel(action: string): string {
  return ACTION_LABELS[action as MemoryFeedbackAction] ?? action
}

function scopeLabel(scope: MemoryScope, projectId: number | null, taskType: string | null): string {
  if (scope === 'PROJECT') {
    const name = projectId != null ? projectNameMap.value.get(projectId) : ''
    return `项目：${name || (projectId != null ? `#${projectId}` : '未指定')}`
  }
  if (scope === 'TASK_TYPE') {
    return `任务：${taskType ? (TASK_TYPE_LABELS[taskType] ?? taskType) : '未指定'}`
  }
  return '全局'
}

function formatTime(value: string | null): string {
  return value ? formatDateTime(value) : '-'
}

async function loadAll(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const [memoryList, candidateList] = await Promise.all([
      fetchMemories(),
      fetchMemoryCandidates(),
    ])
    memories.value = memoryList
    candidates.value = candidateList
  } catch (error) {
    errorMessage.value = messageOf(error, '个人记忆加载失败')
  } finally {
    loading.value = false
  }
}

async function loadProjects(): Promise<void> {
  try {
    const page = await fetchProjects({ pageNum: 1, pageSize: 100 })
    projects.value = page.records.map((project) => ({ id: project.id, name: project.name }))
  } catch {
    projects.value = []
  }
}

function openCreate(): void {
  editingMemory.value = null
  dialogVisible.value = true
}

function openEdit(row: UserMemory): void {
  editingMemory.value = row
  dialogVisible.value = true
}

async function handleSaved(): Promise<void> {
  await loadAll()
}

async function handleToggle(row: UserMemory): Promise<void> {
  busyId.value = row.id
  try {
    if (row.status === 'ACTIVE') {
      await disableMemory(row.id)
      ElMessage.success('记忆已停用，后续任务不再使用')
    } else {
      await enableMemory(row.id)
      ElMessage.success('记忆已重新启用')
    }
    await loadAll()
  } catch (error) {
    ElMessage.error(messageOf(error, '状态切换失败'))
  } finally {
    busyId.value = null
  }
}

async function handleDelete(row: UserMemory): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确认删除记忆「${row.content}」？删除后不再生效，且无法恢复。`,
      '删除记忆',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  busyId.value = row.id
  try {
    await deleteMemory(row.id)
    ElMessage.success('记忆已删除')
    await loadAll()
  } catch (error) {
    ElMessage.error(messageOf(error, '删除失败'))
  } finally {
    busyId.value = null
  }
}

async function openHistory(row: UserMemory): Promise<void> {
  historyTarget.value = row
  historyRows.value = []
  historyVisible.value = true
  historyLoading.value = true
  try {
    historyRows.value = await fetchMemoryFeedbacks(row.id)
  } catch (error) {
    ElMessage.error(messageOf(error, '变更历史加载失败'))
  } finally {
    historyLoading.value = false
  }
}

async function handleAccept(candidate: MemoryCandidate): Promise<void> {
  let content = ''
  try {
    const result = await ElMessageBox.prompt(
      '确认后该候选将转为正式记忆，可在生效前修改内容。',
      '确认候选记忆',
      {
        inputType: 'textarea',
        inputValue: candidate.content,
        confirmButtonText: '确认生效',
        cancelButtonText: '取消',
        inputValidator: (value: string) => {
          const trimmed = (value ?? '').trim()
          if (!trimmed) return '记忆内容不能为空'
          if (trimmed.length > 1000) return '记忆内容不能超过 1000 字'
          return true
        },
      },
    )
    content = String(result.value ?? '').trim()
  } catch {
    return
  }
  candidateBusyId.value = candidate.id
  try {
    await acceptMemoryCandidate(candidate.id, { content })
    ElMessage.success('候选记忆已确认生效')
    await loadAll()
  } catch (error) {
    ElMessage.error(messageOf(error, '候选确认失败'))
  } finally {
    candidateBusyId.value = null
  }
}

async function handleReject(candidate: MemoryCandidate): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `拒绝后该候选不会生效，确认拒绝「${candidate.content}」？`,
      '拒绝候选记忆',
      { type: 'warning', confirmButtonText: '拒绝', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  candidateBusyId.value = candidate.id
  try {
    await rejectMemoryCandidate(candidate.id)
    ElMessage.success('候选记忆已拒绝')
    await loadAll()
  } catch (error) {
    ElMessage.error(messageOf(error, '候选拒绝失败'))
  } finally {
    candidateBusyId.value = null
  }
}

onMounted(() => {
  void loadAll()
  void loadProjects()
})
</script>

<template>
  <el-card shadow="never" class="settings-card memory-card" :data-feature="AGENT_FEATURES.memory">
    <template #header>
      <div class="card-header">
        <span>个人记忆</span>
        <el-button
          size="small"
          type="primary"
          :data-feature="AGENT_FEATURES.memoryAdd"
          @click="openCreate"
        >
          新增记忆
        </el-button>
      </div>
    </template>

    <el-alert
      title="个人记忆只影响 Agent 的表达方式与工作习惯，不作为科研事实、论文证据或引用依据；候选记忆必须经你确认后才生效。"
      type="info"
      :closable="false"
      show-icon
    />

    <StateWrapper :loading="loading" :error="errorMessage" :empty="false" @retry="loadAll">
      <template #loading>
        <LoadingSkeleton :rows="3" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadAll" />
      </template>

      <section class="memory-block">
        <div class="block-head">
          <h4>待确认候选（{{ candidates.length }}）</h4>
          <span class="block-desc">
            来自对话、回答反馈与知识纠错的长期偏好，30 天未处理自动过期
          </span>
        </div>
        <el-table :data="candidates" size="small" row-key="id" class="memory-table">
          <el-table-column prop="content" label="候选内容" min-width="200" show-overflow-tooltip />
          <el-table-column label="类型" width="100">
            <template #default="{ row }">{{ typeLabel(row.memoryType) }}</template>
          </el-table-column>
          <el-table-column label="作用范围" width="130">
            <template #default="{ row }">
              {{ scopeLabel(row.scope, row.projectId, row.taskType) }}
            </template>
          </el-table-column>
          <el-table-column label="来源" width="96">
            <template #default="{ row }">
              {{ CANDIDATE_SOURCE_LABELS[row.sourceType] ?? row.sourceType }}
            </template>
          </el-table-column>
          <el-table-column label="触发原文" min-width="180" show-overflow-tooltip>
            <template #default="{ row }">{{ row.evidenceText || '-' }}</template>
          </el-table-column>
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button
                link
                size="small"
                type="primary"
                :loading="candidateBusyId === row.id"
                :data-feature="AGENT_FEATURES.memoryAccept"
                @click="handleAccept(row)"
              >
                确认
              </el-button>
              <el-button
                link
                size="small"
                type="danger"
                :loading="candidateBusyId === row.id"
                :data-feature="AGENT_FEATURES.memoryReject"
                @click="handleReject(row)"
              >
                拒绝
              </el-button>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty description="暂无待确认候选记忆" :image-size="48" />
          </template>
        </el-table>
      </section>

      <section class="memory-block">
        <div class="block-head">
          <h4>我的记忆（{{ filteredMemories.length }}）</h4>
          <el-select
            v-model="typeFilter"
            size="small"
            clearable
            placeholder="全部类型"
            class="type-filter"
          >
            <el-option value="ANSWER_PREFERENCE" label="回答偏好" />
            <el-option value="RESEARCH_PREFERENCE" label="科研偏好" />
            <el-option value="BEHAVIOR_RULE" label="行为规则" />
            <el-option value="PROJECT_CONTEXT" label="项目上下文" />
          </el-select>
        </div>
        <el-table :data="filteredMemories" size="small" row-key="id" class="memory-table">
          <el-table-column prop="content" label="记忆内容" min-width="220" show-overflow-tooltip />
          <el-table-column label="类型" width="100">
            <template #default="{ row }">{{ typeLabel(row.memoryType) }}</template>
          </el-table-column>
          <el-table-column label="作用范围" width="140">
            <template #default="{ row }">
              {{ scopeLabel(row.scope, row.projectId, row.taskType) }}
            </template>
          </el-table-column>
          <el-table-column label="状态" width="84">
            <template #default="{ row }">
              <el-tag size="small" :type="row.status === 'ACTIVE' ? 'success' : 'info'">
                {{ row.status === 'ACTIVE' ? '已生效' : '已停用' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="来源" width="96">
            <template #default="{ row }">{{ sourceLabel(row.sourceType) }}</template>
          </el-table-column>
          <el-table-column label="最近使用" width="150">
            <template #default="{ row }">{{ formatTime(row.lastUsedAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="230" fixed="right">
            <template #default="{ row }">
              <el-button
                link
                size="small"
                :data-feature="AGENT_FEATURES.memoryEdit"
                @click="openEdit(row)"
              >
                编辑
              </el-button>
              <el-button
                link
                size="small"
                :loading="busyId === row.id"
                :data-feature="AGENT_FEATURES.memoryStatus"
                @click="handleToggle(row)"
              >
                {{ row.status === 'ACTIVE' ? '停用' : '启用' }}
              </el-button>
              <el-button
                link
                size="small"
                :data-feature="AGENT_FEATURES.memoryHistory"
                @click="openHistory(row)"
              >
                历史
              </el-button>
              <el-button
                link
                size="small"
                type="danger"
                :loading="busyId === row.id"
                :data-feature="AGENT_FEATURES.memoryDelete"
                @click="handleDelete(row)"
              >
                删除
              </el-button>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty description="还没有个人记忆，点击右上角「新增记忆」创建" :image-size="48" />
          </template>
        </el-table>
      </section>
    </StateWrapper>

    <MemoryFormDialog
      v-model="dialogVisible"
      :memory="editingMemory"
      :projects="projects"
      @saved="handleSaved"
    />

    <el-dialog
      v-model="historyVisible"
      :title="`变更历史 · ${historyTarget?.content ?? ''}`"
      width="680px"
    >
      <el-table v-loading="historyLoading" :data="historyRows" size="small">
        <el-table-column label="时间" width="160">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="动作" width="96">
          <template #default="{ row }">
            <el-tag size="small" type="info">{{ actionLabel(row.action) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="变更前" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ row.beforeContent || '-' }}</template>
        </el-table-column>
        <el-table-column label="变更后" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ row.afterContent || '-' }}</template>
        </el-table-column>
        <el-table-column label="备注" min-width="110" show-overflow-tooltip>
          <template #default="{ row }">{{ row.note || '-' }}</template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无变更记录" :image-size="48" />
        </template>
      </el-table>
    </el-dialog>
  </el-card>
</template>

<style scoped>
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.memory-block {
  margin-top: var(--space-4);
}

.block-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
}

.block-head h4 {
  margin: 0;
  font-size: var(--font-size-md, 14px);
  font-weight: 600;
  color: var(--color-text-primary);
}

.block-desc {
  font-size: var(--font-size-xs, 12px);
  color: var(--color-text-secondary);
}

.type-filter {
  width: 150px;
}

.memory-table {
  width: 100%;
}
</style>
