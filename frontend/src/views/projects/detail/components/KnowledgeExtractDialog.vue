<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchProjectKnowledge, requestKnowledgeExtraction } from '@/api/knowledge'
import { requestGraphDraft } from '@/api/graph'
import { fetchProjectPapers } from '@/api/paper'
import { fetchTask } from '@/api/task'
import { isApiError } from '@/request/error'
import { usePolling } from '@/composables/usePolling'
import type { TaskStatus } from '@/types/task'
import StatusTag from '@/components/common/StatusTag.vue'

interface Props {
  /** 弹窗可见性，由父组件通过 v-model:visible 控制 */
  visible: boolean
  projectId: number
}

const props = defineProps<Props>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  /** 抽取完成，count 为本次新增候选知识条数，-1 表示无法获取 */
  completed: [count: number]
}>()

/** 抽取任务轮询间隔，与摘要任务保持一致 */
const POLL_INTERVAL_MS = 2000
const PAPER_PAGE_SIZE = 100

interface PaperOption {
  paperId: number
  title: string
}

const papers = ref<PaperOption[]>([])
const papersLoading = ref(false)
const papersError = ref('')
const selectedPaperId = ref<number | null>(null)
const mode = ref<'KNOWLEDGE' | 'GRAPH_DRAFT'>('KNOWLEDGE')
const submitting = ref(false)
const errorMessage = ref('')
const taskId = ref<number | null>(null)
const taskStatus = ref<TaskStatus | ''>('')
const taskErrorMessage = ref('')
const pendingTotalBefore = ref(0)
/** 任务完成后的收尾标志，避免轮询重复触发统计与提示 */
const finishing = ref(false)

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const polling = computed(
  () =>
    !finishing.value && (taskStatus.value === 'PENDING' || taskStatus.value === 'RUNNING'),
)
const canSubmit = computed(
  () => !papersLoading.value && papers.value.length > 0 && !submitting.value && !polling.value,
)
const dialogTitle = computed(() =>
  mode.value === 'GRAPH_DRAFT' ? 'AI 生成图谱草稿' : 'AI 抽取候选知识',
)
const dialogDesc = computed(() =>
  mode.value === 'GRAPH_DRAFT'
    ? '从已解析文献中抽取知识、执行去重并生成候选关系；节点与关系均进入待审核，审核通过后发布。'
    : '从已解析文献中抽取候选知识，抽取结果统一进入「待审核」，审核通过后才会参与 AI 检索。',
)
const submitLabel = computed(() =>
  mode.value === 'GRAPH_DRAFT' ? '生成图谱草稿' : '开始抽取',
)

/** 只有解析完成的文献可以抽取知识，与后端业务规则一致 */
async function loadPapers(): Promise<void> {
  papersLoading.value = true
  papersError.value = ''
  try {
    const result = await fetchProjectPapers(props.projectId, {
      pageNum: 1,
      pageSize: PAPER_PAGE_SIZE,
    })
    papers.value = result.records
      .filter((paper) => paper.parseStatus === 'COMPLETED')
      .map((paper) => ({ paperId: paper.paperId, title: paper.title }))
  } catch (error) {
    papers.value = []
    papersError.value = isApiError(error) ? error.message : '文献列表加载失败，请稍后重试'
  } finally {
    papersLoading.value = false
  }
}

function resetTaskState(): void {
  taskId.value = null
  taskStatus.value = ''
  taskErrorMessage.value = ''
  finishing.value = false
}

watch(
  () => props.visible,
  (visible) => {
    if (!visible) {
      // 关闭后停止轮询；任务本身仍在任务中心继续执行
      resetTaskState()
      return
    }
    selectedPaperId.value = null
    mode.value = 'KNOWLEDGE'
    errorMessage.value = ''
    resetTaskState()
    void loadPapers()
  },
)

/** 查询待审核总数，用于在抽取完成后计算新增条数 */
async function fetchPendingTotal(): Promise<number> {
  const result = await fetchProjectKnowledge(props.projectId, {
    reviewStatus: 'PENDING',
    pageNum: 1,
    pageSize: 1,
  })
  return result.total
}

async function handleSubmit(): Promise<void> {
  if (!canSubmit.value) {
    return
  }
  if (selectedPaperId.value === null) {
    errorMessage.value = '请先选择要抽取的文献'
    return
  }
  submitting.value = true
  errorMessage.value = ''
  try {
    if (mode.value === 'GRAPH_DRAFT') {
      const task = await requestGraphDraft(props.projectId, selectedPaperId.value)
      taskId.value = task.id
      taskStatus.value = task.status
      ElMessage.success('已提交图谱草稿任务，完成后可在图谱页审核节点与关系')
      return
    }
    pendingTotalBefore.value = await fetchPendingTotal()
    const task = await requestKnowledgeExtraction(props.projectId, selectedPaperId.value)
    taskId.value = task.id
    taskStatus.value = task.status
    ElMessage.success('已提交抽取任务，完成后自动刷新候选知识')
  } catch (error) {
    errorMessage.value = isApiError(error) ? error.message : '发起任务失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}

/** 轮询任务状态：完成或失败后自动停止，并回传新增条数 */
async function pollTask(): Promise<void> {
  const currentTaskId = taskId.value
  if (currentTaskId === null || finishing.value) {
    return
  }
  try {
    const task = await fetchTask(currentTaskId)
    taskStatus.value = task.status
    if (task.status === 'COMPLETED') {
      finishing.value = true
      if (mode.value === 'GRAPH_DRAFT') {
        emit('completed', -1)
        dialogVisible.value = false
        return
      }
      let created = -1
      try {
        created = Math.max((await fetchPendingTotal()) - pendingTotalBefore.value, 0)
      } catch {
        created = -1
      }
      emit('completed', created)
      dialogVisible.value = false
    } else if (task.status === 'FAILED' || task.status === 'CANCELLED') {
      taskErrorMessage.value = task.errorMessage || '抽取任务未完成，可稍后重试'
    }
  } catch (error) {
    taskStatus.value = 'FAILED'
    taskErrorMessage.value = isApiError(error) ? error.message : '任务状态查询失败，请稍后重试'
  }
}

usePolling(polling, pollTask, POLL_INTERVAL_MS)
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    :title="dialogTitle"
    width="560px"
    :close-on-click-modal="false"
  >
    <el-alert
      v-if="errorMessage"
      class="form-alert"
      :title="errorMessage"
      type="error"
      :closable="false"
      show-icon
    />
    <el-alert
      v-if="taskErrorMessage"
      class="form-alert"
      :title="taskErrorMessage"
      type="error"
      :closable="false"
      show-icon
    />
    <p class="dialog-desc">{{ dialogDesc }}</p>

    <el-radio-group v-model="mode" class="mode-switch" :disabled="polling">
      <el-radio-button value="KNOWLEDGE">仅抽取候选知识</el-radio-button>
      <el-radio-button value="GRAPH_DRAFT">抽取并生成图谱草稿</el-radio-button>
    </el-radio-group>

    <el-select
      v-model="selectedPaperId"
      class="paper-select"
      clearable
      filterable
      :loading="papersLoading"
      :disabled="polling"
      placeholder="选择要抽取的文献"
    >
      <el-option
        v-for="paper in papers"
        :key="paper.paperId"
        :label="paper.title"
        :value="paper.paperId"
      />
    </el-select>
    <p v-if="papersError" class="select-hint select-hint--danger">
      {{ papersError }}
      <el-button link type="primary" @click="loadPapers">重新加载</el-button>
    </p>
    <p v-else-if="!papersLoading && papers.length === 0" class="select-hint">
      项目内暂无已解析文献，请先在「项目文献」上传并等待解析完成。
    </p>

    <div v-if="polling" class="task-progress">
      <StatusTag :status="taskStatus" />
      <span class="select-hint">任务执行中，每 2 秒查询一次状态，完成后自动关闭并刷新列表。</span>
    </div>

    <template #footer>
      <el-button :disabled="polling" @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting || polling" :disabled="!canSubmit" @click="handleSubmit">
        {{ submitLabel }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.form-alert {
  margin-bottom: var(--space-3);
}

.dialog-desc {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.mode-switch {
  margin-bottom: var(--space-3);
}

.paper-select {
  width: 100%;
}

.select-hint {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.select-hint--danger {
  color: var(--color-danger);
}

.task-progress {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-3);
}

.task-progress .select-hint {
  margin: 0;
}
</style>
