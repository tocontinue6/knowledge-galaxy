<script setup lang="ts">
import { computed } from 'vue'
import type { TaskItem } from '@/types/task'
import { formatDateTime } from '@/utils/format'
import { taskTypeLabel, taskStageLabel } from '@/utils/task'
import StatusTag from '@/components/common/StatusTag.vue'

const props = defineProps<{ task: TaskItem | null }>()

const emit = defineEmits<{
  retry: [task: TaskItem]
  cancel: [task: TaskItem]
}>()

/** 只有失败任务可以重试，达到重试上限后按钮置灰 */
const retryLimitReached = computed(() => {
  const task = props.task
  return !!task && task.retryCount >= task.maxRetry
})

/** 只有等待中与运行中的任务可以取消 */
const canCancel = computed(() => {
  const task = props.task
  return !!task && (task.status === 'PENDING' || task.status === 'RUNNING')
})

/** 进度条颜色与状态徽章保持一致：完成绿、失败红、其余为品牌蓝 */
const progressStatus = computed<'' | 'success' | 'exception'>(() => {
  if (props.task?.status === 'COMPLETED') {
    return 'success'
  }
  if (props.task?.status === 'FAILED') {
    return 'exception'
  }
  return ''
})
</script>

<template>
  <div v-if="task" class="task-panel">
    <el-descriptions :column="2" border>
      <el-descriptions-item label="任务编号">#{{ task.id }}</el-descriptions-item>
      <el-descriptions-item label="任务类型">{{ taskTypeLabel(task.taskType) }}</el-descriptions-item>
      <el-descriptions-item label="状态">
        <StatusTag :status="task.status" />
      </el-descriptions-item>
      <el-descriptions-item label="进度">
        <el-progress :percentage="task.progress" :status="progressStatus" :stroke-width="8" />
      </el-descriptions-item>
      <el-descriptions-item label="执行阶段">
        {{ taskStageLabel(task.currentStage) }}
      </el-descriptions-item>
      <el-descriptions-item label="重试次数">
        {{ task.retryCount }} / {{ task.maxRetry }}
      </el-descriptions-item>
      <el-descriptions-item label="关联对象">
        {{ task.businessId ? `#${task.businessId}` : '—' }}
      </el-descriptions-item>
      <el-descriptions-item label="创建时间">
        {{ formatDateTime(task.createdAt) }}
      </el-descriptions-item>
      <el-descriptions-item label="开始时间">
        {{ task.startedAt ? formatDateTime(task.startedAt) : '—' }}
      </el-descriptions-item>
      <el-descriptions-item label="结束时间" :span="2">
        {{ task.finishedAt ? formatDateTime(task.finishedAt) : '—' }}
      </el-descriptions-item>
    </el-descriptions>

    <el-alert
      v-if="task.status === 'FAILED'"
      class="task-error"
      type="error"
      :closable="false"
      show-icon
      title="失败原因"
      :description="task.errorMessage || '任务失败，原因未知'"
    />

    <div class="task-actions">
      <el-button
        v-if="task.status === 'FAILED'"
        type="primary"
        plain
        :disabled="retryLimitReached"
        @click="emit('retry', task)"
      >
        重试
      </el-button>
      <el-button v-if="canCancel" type="danger" plain @click="emit('cancel', task)">
        取消任务
      </el-button>
      <span v-if="retryLimitReached" class="task-tip">重试次数已达上限，无法再次重试</span>
    </div>
  </div>
  <p v-else class="task-empty">暂无任务数据</p>
</template>

<style scoped>
.task-panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.task-error {
  align-items: flex-start;
}

.task-actions {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.task-tip {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.task-empty {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}
</style>
