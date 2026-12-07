<script setup lang="ts">
import type { KnowledgeItem, KnowledgeType } from '@/types/knowledge'
import { formatDateTime } from '@/utils/format'
import { KNOWLEDGE_TYPE_LABELS } from '@/utils/knowledge'
import KnowledgeReviewTag from './KnowledgeReviewTag.vue'

interface Props {
  records: KnowledgeItem[]
  /** 来源数按行懒加载，未取到前显示占位 */
  sourceCounts?: Record<number, number>
  /** 全局页需要展示所属项目，项目页不传 */
  projectNames?: Record<number, string>
  showProject?: boolean
}

const props = withDefaults(defineProps<Props>(), {
  sourceCounts: () => ({}),
  projectNames: () => ({}),
  showProject: false,
})

const emit = defineEmits<{
  view: [id: number]
  edit: [item: KnowledgeItem]
  remove: [item: KnowledgeItem]
}>()

function projectName(projectId: number): string {
  return props.projectNames[projectId] ?? `项目 #${projectId}`
}

/** 表格插槽行数据由组件库以宽松类型给出，这里统一在此收窄 */
function typeLabel(type: KnowledgeType): string {
  return KNOWLEDGE_TYPE_LABELS[type]
}

function sourceCount(knowledgeId: number): string {
  const count = props.sourceCounts[knowledgeId]
  return count === undefined ? '—' : String(count)
}
</script>

<template>
  <el-table :data="props.records" row-key="id" stripe>
    <el-table-column prop="title" label="标题" min-width="240" show-overflow-tooltip />
    <el-table-column label="类型" width="110">
      <template #default="{ row }">
        <el-tag type="info" size="small" effect="plain">
          {{ typeLabel(row.knowledgeType) }}
        </el-tag>
      </template>
    </el-table-column>
    <el-table-column label="审核状态" min-width="210">
      <template #default="{ row }">
        <KnowledgeReviewTag :status="row.reviewStatus" :note="row.reviewNote" />
      </template>
    </el-table-column>
    <el-table-column v-if="props.showProject" label="所属项目" min-width="160" show-overflow-tooltip>
      <template #default="{ row }">{{ projectName(row.projectId) }}</template>
    </el-table-column>
    <el-table-column label="来源数" width="90">
      <template #default="{ row }">{{ sourceCount(row.id) }}</template>
    </el-table-column>
    <el-table-column label="更新时间" width="170">
      <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
    </el-table-column>
    <el-table-column label="操作" width="180" fixed="right">
      <template #default="{ row }">
        <el-button link type="primary" @click="emit('view', row.id)">详情</el-button>
        <el-button link type="primary" @click="emit('edit', row)">编辑</el-button>
        <el-button link type="danger" @click="emit('remove', row)">删除</el-button>
      </template>
    </el-table-column>
  </el-table>
</template>
