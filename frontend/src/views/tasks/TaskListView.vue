<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { cancelTask, fetchTasks, retryTask } from '@/api/task'
import { isApiError } from '@/request/error'
import { usePagination } from '@/composables/usePagination'
import { usePolling } from '@/composables/usePolling'
import type { TaskItem, TaskStatus } from '@/types/task'
import { formatDateTime } from '@/utils/format'
import { taskTypeLabel, taskStageLabel } from '@/utils/task'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import TaskDetailPanel from './components/TaskDetailPanel.vue'

/** 运行中任务的刷新间隔 */
const POLL_INTERVAL_MS = 3000

const records = ref<TaskItem[]>([])
const loading = ref(true)
const errorMessage = ref('')
const statusFilter = ref<TaskStatus | ''>('')
const drawerVisible = ref(false)
const activeTaskId = ref<number | null>(null)

const { pageNum, pageSize, total, applyPage } = usePagination()

const isEmpty = computed(() => !loading.value && !errorMessage.value && records.value.length === 0)
/** 抽屉内容直接取自列表数据，轮询刷新后自动同步 */
const activeTask = computed<TaskItem | null>(
  () => records.value.find((task) => task.id === activeTaskId.value) ?? null,
)
const hasActiveTask = computed(() =>
  records.value.some((task) => task.status === 'PENDING' || task.status === 'RUNNING'),
)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

/** silent 为真时不展示骨架屏，避免轮询刷新造成闪烁 */
async function loadTasks(silent = false): Promise<void> {
  if (!silent) {
    loading.value = true
  }
  errorMessage.value = ''
  try {
    const result = await fetchTasks({
      status: statusFilter.value,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    records.value = result.records
    applyPage(result)
  } catch (error) {
    records.value = []
    errorMessage.value = resolveErrorMessage(error, '任务列表加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

// 存在等待中或运行中的任务时每 3 秒静默刷新，页面卸载时自动停止
usePolling(
  hasActiveTask,
  () => loadTasks(true),
  POLL_INTERVAL_MS,
)

watch(statusFilter, () => {
  drawerVisible.value = false
  pageNum.value = 1
  void loadTasks()
})

onMounted(() => {
  void loadTasks()
})

function handlePageChange(value: number): void {
  if (value === pageNum.value) {
    return
  }
  pageNum.value = value
  void loadTasks()
}

function handleSizeChange(value: number): void {
  pageSize.value = value
  pageNum.value = 1
  void loadTasks()
}

function progressStatus(task: TaskItem): '' | 'success' | 'exception' {
  if (task.status === 'COMPLETED') {
    return 'success'
  }
  if (task.status === 'FAILED') {
    return 'exception'
  }
  return ''
}

function openDetail(task: TaskItem): void {
  activeTaskId.value = task.id
  drawerVisible.value = true
}

async function handleRetry(task: TaskItem): Promise<void> {
  try {
    await retryTask(task.id)
    ElMessage.success('已提交重试，任务重新排队')
    await loadTasks(true)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '重试失败，请稍后重试'))
  }
}

async function handleCancel(task: TaskItem): Promise<void> {
  try {
    await ElMessageBox.confirm('取消后任务将停止执行且无法恢复，确认取消吗？', '取消任务', {
      type: 'warning',
      confirmButtonText: '确认取消',
      cancelButtonText: '返回',
    })
  } catch {
    return
  }

  try {
    await cancelTask(task.id)
    ElMessage.success('任务已取消')
    await loadTasks(true)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '取消失败，请稍后重试'))
  }
}
</script>

<template>
  <section class="task-list">
    <header class="page-header">
      <div>
        <h2 class="page-title">任务中心</h2>
        <p class="page-desc">展示解析、摘要、知识抽取与图谱草稿等后台任务，运行中任务每 3 秒自动刷新。</p>
      </div>
      <el-select v-model="statusFilter" class="toolbar-status" placeholder="全部状态" clearable>
        <el-option label="等待中" value="PENDING" />
        <el-option label="运行中" value="RUNNING" />
        <el-option label="已完成" value="COMPLETED" />
        <el-option label="失败" value="FAILED" />
        <el-option label="已取消" value="CANCELLED" />
      </el-select>
    </header>

    <el-card shadow="never" class="list-card">
      <StateWrapper :loading="loading" :error="errorMessage" :empty="isEmpty" @retry="loadTasks">
        <template #loading>
          <LoadingSkeleton :rows="6" />
        </template>
        <template #error>
          <ErrorState :message="errorMessage" @retry="loadTasks" />
        </template>
        <template #empty>
          <EmptyState title="暂无任务" description="上传 PDF 后会自动创建解析任务" />
        </template>
        <el-table :data="records" stripe>
          <el-table-column label="任务编号" width="110">
            <template #default="{ row }">#{{ row.id }}</template>
          </el-table-column>
          <el-table-column label="类型" width="120">
            <template #default="{ row }">{{ taskTypeLabel(row.taskType) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <StatusTag :status="row.status" />
            </template>
          </el-table-column>
          <el-table-column label="进度" min-width="200">
            <template #default="{ row }">
              <el-progress
                :percentage="row.progress"
                :status="progressStatus(row)"
                :stroke-width="8"
              />
              <p v-if="row.currentStage" class="stage-hint">
                {{ taskStageLabel(row.currentStage) }}
              </p>
            </template>
          </el-table-column>
          <el-table-column label="重试" width="100">
            <template #default="{ row }">{{ row.retryCount }} / {{ row.maxRetry }}</template>
          </el-table-column>
          <el-table-column label="创建时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="190" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="openDetail(row)">详情</el-button>
              <el-button
                v-if="row.status === 'FAILED'"
                link
                type="primary"
                :disabled="row.retryCount >= row.maxRetry"
                @click="handleRetry(row)"
              >
                重试
              </el-button>
              <el-button
                v-if="row.status === 'PENDING' || row.status === 'RUNNING'"
                link
                type="danger"
                @click="handleCancel(row)"
              >
                取消
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </StateWrapper>

      <div v-if="total > 0" class="pager">
        <el-pagination
          :current-page="pageNum"
          :page-size="pageSize"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          background
          @current-change="handlePageChange"
          @size-change="handleSizeChange"
        />
      </div>
    </el-card>

    <el-drawer v-model="drawerVisible" title="任务详情" size="440px">
      <TaskDetailPanel :task="activeTask" @retry="handleRetry" @cancel="handleCancel" />
    </el-drawer>
  </section>
</template>

<style scoped>
.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  margin-bottom: var(--space-5);
}

.page-title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-xl);
  color: var(--color-text-primary);
}

.page-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.toolbar-status {
  width: 160px;
}

.list-card {
  border-radius: var(--radius-lg);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-4);
}

.stage-hint {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
