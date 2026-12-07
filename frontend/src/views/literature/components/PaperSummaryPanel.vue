<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchSummary, requestSummary } from '@/api/analysis'
import { fetchTask } from '@/api/task'
import { isApiError, ResultCode } from '@/request/error'
import { usePolling } from '@/composables/usePolling'
import type {
  PartialSummaryContent,
  PaperSummary,
  StructuredSummaryContent,
  SummaryContent,
} from '@/types/analysis'
import type { PaperParseStatus } from '@/types/paper'
import type { TaskStatus } from '@/types/task'
import { formatDateTime } from '@/utils/format'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import SummaryFieldGrid from './SummaryFieldGrid.vue'

/** 摘要任务轮询间隔，与契约约定的 2 秒一致 */
const POLL_INTERVAL_MS = 2000

interface Props {
  paperId: number
  parseStatus: PaperParseStatus
}

const props = defineProps<Props>()

const summary = ref<PaperSummary | null>(null)
const loading = ref(true)
const loadErrorMessage = ref('')
const requesting = ref(false)
const taskId = ref<number | null>(null)
const taskStatus = ref<TaskStatus | ''>('')
const taskErrorMessage = ref('')

/** 只有解析完成的文献才能生成摘要，与后端业务规则一致 */
const canAnalyze = computed(() => props.parseStatus === 'COMPLETED')
const hasSummary = computed(() => summary.value !== null)
const polling = computed(
  () => taskStatus.value === 'PENDING' || taskStatus.value === 'RUNNING',
)

/** 摘要字段结构由 status 决定，用类型守卫收窄后再渲染对应视图 */
function isStructuredContent(content: SummaryContent): content is StructuredSummaryContent {
  return 'researchProblem' in content
}

function isPartialContent(content: SummaryContent): content is PartialSummaryContent {
  return 'rawText' in content
}

const structuredContent = computed<StructuredSummaryContent | null>(() => {
  const content = summary.value?.content
  return content && isStructuredContent(content) ? content : null
})

const partialContent = computed<PartialSummaryContent | null>(() => {
  const content = summary.value?.content
  return content && isPartialContent(content) ? content : null
})

const isPartial = computed(() => summary.value?.status === 'PARTIAL')

const summaryMeta = computed(() => {
  const current = summary.value
  if (!current) {
    return ''
  }
  const parts = [current.modelName || '未知模型', `版本 v${current.version ?? 1}`]
  if (current.createdAt) {
    parts.push(formatDateTime(current.createdAt))
  }
  return parts.join(' · ')
})

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

/** 未生成摘要时后端返回 404 / 40400，属于空态而非错误 */
async function loadSummary(): Promise<void> {
  loading.value = true
  loadErrorMessage.value = ''
  try {
    summary.value = await fetchSummary(props.paperId)
  } catch (error) {
    summary.value = null
    if (!(isApiError(error) && error.code === ResultCode.NOT_FOUND)) {
      loadErrorMessage.value = resolveErrorMessage(error, '摘要加载失败，请稍后重试')
    }
  } finally {
    loading.value = false
  }
}

function resetTaskState(): void {
  taskId.value = null
  taskStatus.value = ''
  taskErrorMessage.value = ''
}

async function startAnalysis(): Promise<void> {
  if (requesting.value || polling.value || !canAnalyze.value) {
    return
  }
  requesting.value = true
  taskErrorMessage.value = ''
  try {
    const task = await requestSummary(props.paperId)
    taskId.value = task.id
    taskStatus.value = task.status
    ElMessage.success('已提交分析任务，完成后自动刷新摘要')
  } catch (error) {
    taskErrorMessage.value = resolveErrorMessage(error, '发起分析失败，请稍后重试')
  } finally {
    requesting.value = false
  }
}

/** 轮询任务状态：完成或失败后由 polling 计算属性自动停止，并刷新摘要 */
async function pollTask(): Promise<void> {
  const currentTaskId = taskId.value
  if (currentTaskId === null) {
    return
  }
  try {
    const task = await fetchTask(currentTaskId)
    taskStatus.value = task.status
    if (task.status === 'COMPLETED') {
      ElMessage.success('摘要生成完成')
      await loadSummary()
    } else if (task.status === 'FAILED' || task.status === 'CANCELLED') {
      taskErrorMessage.value = task.errorMessage || '分析任务未完成，可稍后重试'
    }
  } catch (error) {
    taskStatus.value = 'FAILED'
    taskErrorMessage.value = resolveErrorMessage(error, '任务状态查询失败，请稍后重试')
  }
}

usePolling(polling, pollTask, POLL_INTERVAL_MS)

watch(
  () => props.paperId,
  () => {
    resetTaskState()
    void loadSummary()
  },
  { immediate: true },
)
</script>

<template>
  <el-card shadow="never" class="analysis-card">
    <template #header>
      <div class="card-header">
        <div class="card-heading">
          <span class="card-title">AI 分析</span>
          <span v-if="summaryMeta" class="card-hint">{{ summaryMeta }}</span>
        </div>
        <div class="card-actions">
          <StatusTag v-if="polling" :status="taskStatus" />
          <el-tooltip
            :disabled="canAnalyze"
            content="文献解析完成后可生成摘要"
            placement="top"
          >
            <span class="action-wrap">
              <el-button
                type="primary"
                size="small"
                :loading="requesting || polling"
                :disabled="!canAnalyze"
                @click="startAnalysis"
              >
                {{ hasSummary ? '重新生成' : 'AI 分析' }}
              </el-button>
            </span>
          </el-tooltip>
        </div>
      </div>
    </template>

    <p v-if="polling" class="polling-hint">正在生成摘要，每 2 秒自动刷新任务状态，请稍候。</p>

    <el-alert
      v-if="taskErrorMessage"
      class="section-alert"
      :title="taskErrorMessage"
      type="error"
      :closable="false"
      show-icon
    />

    <div v-if="loading" class="analysis-state">
      <LoadingSkeleton :rows="6" />
    </div>

    <div v-else-if="loadErrorMessage" class="analysis-state">
      <ErrorState :message="loadErrorMessage" @retry="loadSummary" />
    </div>

    <EmptyState
      v-else-if="!summary"
      title="还没有生成摘要"
      :description="
        canAnalyze
          ? '点击右上角「AI 分析」生成结构化摘要，覆盖研究问题、方法、结果、创新点与局限等九个字段。'
          : '文献解析完成后才能生成摘要，请先在项目资料中等待解析任务结束。'
      "
    />

    <template v-else>
      <el-alert
        v-if="isPartial"
        class="section-alert"
        type="warning"
        :closable="false"
        show-icon
        title="模型输出不是合法的结构化 JSON，本次仅返回部分结果"
        :description="partialContent?.notice ?? '已保留模型原文，请以原文为准或重新生成。'"
      />

      <SummaryFieldGrid
        v-if="structuredContent"
        :paper-id="paperId"
        :content="structuredContent"
      />

      <el-collapse v-if="isPartial && partialContent" class="raw-collapse">
        <el-collapse-item title="查看模型原文" name="raw">
          <pre class="raw-text">{{ partialContent.rawText }}</pre>
        </el-collapse-item>
      </el-collapse>
    </template>
  </el-card>
</template>

<style scoped>
.analysis-card {
  margin-bottom: var(--space-4);
  border-radius: var(--radius-lg);
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.card-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-3);
  min-width: 0;
}

.card-title {
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.card-hint {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.card-actions {
  display: flex;
  flex: none;
  align-items: center;
  gap: var(--space-2);
}

/* 禁用态按钮不触发鼠标事件，需要外层容器承载提示 */
.action-wrap {
  display: inline-flex;
}

.polling-hint {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.section-alert {
  margin-bottom: var(--space-3);
}

.analysis-state {
  padding: var(--space-2) 0;
}

.raw-collapse {
  margin-top: var(--space-3);
}

.raw-text {
  margin: 0;
  padding: var(--space-3);
  max-height: 320px;
  overflow: auto;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-sm);
}
</style>
