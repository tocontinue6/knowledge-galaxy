<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { cancelTask, fetchTask, retryTask } from '@/api/task'
import { isApiError } from '@/request/error'
import { usePolling } from '@/composables/usePolling'
import type { TaskItem } from '@/types/task'
import StateWrapper from '@/components/common/StateWrapper.vue'
import BackLink from '@/components/common/BackLink.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import TaskDetailPanel from './components/TaskDetailPanel.vue'

/** 运行中任务的刷新间隔，与任务中心保持一致 */
const POLL_INTERVAL_MS = 3000

const route = useRoute()
const router = useRouter()

const task = ref<TaskItem | null>(null)
const loading = ref(true)
const errorMessage = ref('')

const taskId = computed(() => Number(route.params.id ?? 0))
const isActive = computed(
  () => task.value?.status === 'PENDING' || task.value?.status === 'RUNNING',
)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

/** silent 为真时为轮询刷新，不展示骨架屏 */
async function loadTask(silent = false): Promise<void> {
  if (!taskId.value) {
    loading.value = false
    errorMessage.value = '任务编号不合法'
    return
  }
  if (!silent) {
    loading.value = true
  }
  errorMessage.value = ''
  try {
    task.value = await fetchTask(taskId.value)
  } catch (error) {
    task.value = null
    errorMessage.value = resolveErrorMessage(error, '任务详情加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

// 任务处于等待中或运行中时每 3 秒静默刷新，离开页面时自动停止
usePolling(
  isActive,
  () => loadTask(true),
  POLL_INTERVAL_MS,
)

onMounted(() => {
  void loadTask()
})

function goBack(): void {
  void router.push('/tasks')
}

async function handleRetry(target: TaskItem): Promise<void> {
  try {
    task.value = await retryTask(target.id)
    ElMessage.success('已提交重试，任务重新排队')
    await loadTask(true)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '重试失败，请稍后重试'))
  }
}

async function handleCancel(target: TaskItem): Promise<void> {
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
    task.value = await cancelTask(target.id)
    ElMessage.success('任务已取消')
    await loadTask(true)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '取消失败，请稍后重试'))
  }
}
</script>

<template>
  <section class="task-detail">
    <header class="page-header">
      <div>
        <h2 class="page-title">任务详情</h2>
        <p class="page-desc">展示任务进度与失败原因，运行中任务每 3 秒自动刷新。</p>
      </div>
      <BackLink label="返回任务列表" @click="goBack" />
    </header>

    <el-card shadow="never" class="detail-card">
      <StateWrapper :loading="loading && !task" :error="errorMessage" @retry="loadTask">
        <template #loading>
          <LoadingSkeleton :rows="6" />
        </template>
        <template #error>
          <ErrorState :message="errorMessage" @retry="loadTask" />
        </template>
        <TaskDetailPanel :task="task" @retry="handleRetry" @cancel="handleCancel" />
      </StateWrapper>
    </el-card>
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

.detail-card {
  border-radius: var(--radius-lg);
}
</style>
