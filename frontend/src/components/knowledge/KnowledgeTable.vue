<script setup lang="ts">
import type { KnowledgeItem, KnowledgeType } from '@/types/knowledge'
import { KNOWLEDGE_TYPE_LABELS } from '@/utils/knowledge'
import KnowledgeReviewTag from './KnowledgeReviewTag.vue'

interface Props {
  records: KnowledgeItem[]
  /** 全局页需要展示所属项目，项目页不传 */
  projectNames?: Record<number, string>
  showProject?: boolean
}

const props = withDefaults(defineProps<Props>(), {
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

/** 查看详情改为点击整行，操作列只保留编辑与删除 */
function handleRowCommand(command: string, item: KnowledgeItem): void {
  if (command === 'edit') {
    emit('edit', item)
  } else if (command === 'remove') {
    emit('remove', item)
  }
}
</script>

<template>
  <el-table
    :data="props.records"
    row-key="id"
    stripe
    class="knowledge-table"
    @row-click="(row: KnowledgeItem) => emit('view', row.id)"
  >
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
    <el-table-column label="操作" width="90" align="center" fixed="right">
      <template #default="{ row }">
        <span class="row-actions" @click.stop>
          <el-dropdown trigger="click" placement="bottom-end" @command="handleRowCommand($event, row)">
            <button type="button" class="row-more" aria-label="更多知识操作">⋯</button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="edit">编辑</el-dropdown-item>
                <el-dropdown-item command="remove" divided>删除</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </span>
      </template>
    </el-table-column>
  </el-table>
</template>

<style scoped>
.knowledge-table :deep(.el-table__row) {
  cursor: pointer;
}

.row-actions {
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.row-more {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  padding: 0;
  font-size: var(--font-size-lg);
  line-height: 1;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: none;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  transition: color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.row-more:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-page);
  border-color: var(--color-border);
}
</style>
