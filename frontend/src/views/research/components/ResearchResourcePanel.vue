<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { isApiError } from '@/request/error'
import { usePagination } from '@/composables/usePagination'
import type { ResearchRecord } from '@/types/research'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import ResearchFormDialog from './ResearchFormDialog.vue'
import ResearchDetailDrawer from './ResearchDetailDrawer.vue'
import {
  columnText,
  resolveStatusStyle,
  type ResearchColumn,
  type ResearchResourceConfig,
  type ResearchStatusStyle,
} from '../researchResources'

interface Props {
  projectId: number
  /** 当前页签对应的资源配置，五类资源共用本面板 */
  config: ResearchResourceConfig
}

const props = defineProps<Props>()

/** 关键字防抖 300ms，避免每次输入都触发列表请求 */
const KEYWORD_DEBOUNCE_MS = 300

const records = ref<ResearchRecord[]>([])
const loading = ref(true)
const errorMessage = ref('')
const keyword = ref('')
const keywordInput = ref('')
const formVisible = ref(false)
const editingRecord = ref<ResearchRecord | null>(null)
const drawerVisible = ref(false)
const detailRecord = ref<ResearchRecord | null>(null)

const { pageNum, pageSize, total, applyPage } = usePagination()

const isEmpty = computed(
  () => !loading.value && !errorMessage.value && records.value.length === 0,
)
const hasFilter = computed(() => keyword.value.trim() !== '')

let keywordTimer = 0

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadRecords(): Promise<void> {
  if (!props.projectId) {
    loading.value = false
    records.value = []
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await props.config.list(props.projectId, {
      keyword: keyword.value,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    records.value = result.records
    applyPage(result)
  } catch (error) {
    records.value = []
    errorMessage.value = resolveErrorMessage(
      error,
      `${props.config.singular}列表加载失败，请稍后重试`,
    )
  } finally {
    loading.value = false
  }
}

watch(keywordInput, (value) => {
  window.clearTimeout(keywordTimer)
  keywordTimer = window.setTimeout(() => {
    keyword.value = value.trim()
  }, KEYWORD_DEBOUNCE_MS)
})

watch(keyword, () => {
  pageNum.value = 1
  void loadRecords()
})

watch(
  () => props.projectId,
  () => {
    pageNum.value = 1
    void loadRecords()
  },
)

onMounted(loadRecords)

onBeforeUnmount(() => window.clearTimeout(keywordTimer))

function handlePageChange(value: number): void {
  if (value === pageNum.value) {
    return
  }
  pageNum.value = value
  void loadRecords()
}

function handleSizeChange(value: number): void {
  pageSize.value = value
  pageNum.value = 1
  void loadRecords()
}

/** 记录联合类型按字段名取值，列配置与后端字段同名 */
function cell(row: ResearchRecord, key: string): unknown {
  return (row as unknown as Record<string, unknown>)[key]
}

function titleText(row: ResearchRecord): string {
  const value = cell(row, props.config.titleKey)
  return typeof value === 'string' && value.trim() !== '' ? value : '未命名记录'
}

function statusOf(column: ResearchColumn, row: ResearchRecord): ResearchStatusStyle {
  return resolveStatusStyle(column.statusStyles, cell(row, column.key))
}

function openCreate(): void {
  editingRecord.value = null
  formVisible.value = true
}

function openEdit(row: ResearchRecord): void {
  editingRecord.value = row
  formVisible.value = true
}

function openDetail(row: ResearchRecord): void {
  detailRecord.value = row
  drawerVisible.value = true
}

function handleSaved(): void {
  void loadRecords()
}

async function handleRemove(row: ResearchRecord): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确认删除「${titleText(row)}」吗？删除后不可恢复。`,
      `删除${props.config.singular}`,
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await props.config.remove(row.id)
    ElMessage.success('已删除')
    // 删除当前页最后一条时回退一页，避免停留在空页
    if (records.value.length === 1 && pageNum.value > 1) {
      pageNum.value -= 1
    }
    await loadRecords()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除失败，请稍后重试'))
  }
}
</script>

<template>
  <div class="resource-panel">
    <div class="panel-toolbar">
      <el-input
        v-model="keywordInput"
        class="toolbar-search"
        :placeholder="config.searchPlaceholder"
        clearable
      />
      <el-button type="primary" @click="openCreate">新建{{ config.singular }}</el-button>
    </div>

    <StateWrapper :loading="loading" :error="errorMessage" :empty="isEmpty" @retry="loadRecords">
      <template #loading>
        <LoadingSkeleton :rows="5" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadRecords" />
      </template>
      <template #empty>
        <EmptyState
          :title="hasFilter ? '当前关键字下没有匹配记录' : `暂无${config.singular}`"
          :description="hasFilter ? '可调整关键字后重试' : config.emptyHint"
        />
      </template>

      <el-table :data="records" row-key="id" stripe>
        <el-table-column
          v-for="column in config.columns"
          :key="column.key"
          :label="column.label"
          :width="column.width"
          :min-width="column.minWidth"
          show-overflow-tooltip
        >
          <template #default="{ row }">
            <el-tag
              v-if="column.kind === 'status'"
              :type="statusOf(column, row).type"
              size="small"
              effect="plain"
            >
              {{ statusOf(column, row).label }}
            </el-tag>
            <span v-else class="cell-text">{{ columnText(column, cell(row, column.key)) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" @click="handleRemove(row)">删除</el-button>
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

    <ResearchFormDialog
      v-model:visible="formVisible"
      :project-id="projectId"
      :config="config"
      :record="editingRecord"
      @saved="handleSaved"
    />
    <ResearchDetailDrawer v-model:visible="drawerVisible" :config="config" :record="detailRecord" />
  </div>
</template>

<style scoped>
.panel-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.toolbar-search {
  width: 280px;
}

.cell-text {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-4);
}
</style>
