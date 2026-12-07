<script setup lang="ts">
import { computed } from 'vue'
import type { ProjectStatus } from '@/types/project'

const props = defineProps<{ status: ProjectStatus | string }>()

type TagType = 'success' | 'info' | 'warning'

/** 状态徽章文案与颜色，未知状态按告警色兜底 */
const tagMeta = computed<{ label: string; type: TagType }>(() => {
  if (props.status === 'ACTIVE') {
    return { label: '进行中', type: 'success' }
  }
  if (props.status === 'ARCHIVED') {
    return { label: '已归档', type: 'info' }
  }
  return { label: props.status || '未知状态', type: 'warning' }
})
</script>

<template>
  <el-tag :type="tagMeta.type" size="small" effect="light">{{ tagMeta.label }}</el-tag>
</template>
