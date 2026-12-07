<script setup lang="ts">
import { computed } from 'vue'

/** 状态色调：成功绿、失败红、运行中蓝、等待灰 */
type StatusTone = 'primary' | 'success' | 'danger' | 'info'

interface StatusMeta {
  label: string
  tone: StatusTone
}

/**
 * 文件状态与任务状态共用一套颜色语义，避免两个页面各自定义造成不一致。
 * 文件：UPLOADING/UPLOADED/PROCESSING/COMPLETED/FAILED
 * 任务：PENDING/RUNNING/COMPLETED/FAILED/CANCELLED
 */
const STATUS_META: Record<string, StatusMeta> = {
  UPLOADING: { label: '上传中', tone: 'primary' },
  UPLOADED: { label: '待处理', tone: 'info' },
  PROCESSING: { label: '解析中', tone: 'primary' },
  COMPLETED: { label: '已完成', tone: 'success' },
  FAILED: { label: '失败', tone: 'danger' },
  PENDING: { label: '等待中', tone: 'info' },
  RUNNING: { label: '运行中', tone: 'primary' },
  CANCELLED: { label: '已取消', tone: 'info' },
}

const props = defineProps<{ status: string }>()

const meta = computed<StatusMeta>(
  () => STATUS_META[props.status] ?? { label: props.status || '未知状态', tone: 'info' },
)
</script>

<template>
  <el-tag :type="meta.tone" size="small" effect="light">{{ meta.label }}</el-tag>
</template>
