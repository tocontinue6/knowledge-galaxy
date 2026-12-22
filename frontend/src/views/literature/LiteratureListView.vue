<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { TableInstance } from 'element-plus'
import { fetchGlobalPapers } from '@/api/paper'
import { isApiError } from '@/request/error'
import { usePagination } from '@/composables/usePagination'
import type { GlobalPaperItem } from '@/types/paper'
import { formatDateTime } from '@/utils/format'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import LinkPaperDialog from './components/LinkPaperDialog.vue'
import PaperCompareDialog from './components/PaperCompareDialog.vue'

/** 一次最多比较 4 篇，与后端业务规则一致 */
const MAX_COMPARE_COUNT = 4
/** 一次比较至少 2 篇 */
const MIN_COMPARE_COUNT = 2

const router = useRouter()

const records = ref<GlobalPaperItem[]>([])
const loading = ref(true)
const errorMessage = ref('')
const keyword = ref('')
const linkVisible = ref(false)
const linkingPaper = ref<GlobalPaperItem | null>(null)
const selectedPapers = ref<GlobalPaperItem[]>([])
const compareVisible = ref(false)
const tableRef = ref<TableInstance>()

const { pageNum, pageSize, total, applyPage } = usePagination()

const isEmpty = computed(
  () => !loading.value && !errorMessage.value && records.value.length === 0,
)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function joinAuthors(authors: string[]): string {
  return authors.length > 0 ? authors.join('、') : '—'
}

async function loadPapers(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchGlobalPapers({
      keyword: keyword.value,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    records.value = result.records
    // 数据刷新后清空对比选择，避免选中项与当前列表不一致
    selectedPapers.value = []
    tableRef.value?.clearSelection()
    applyPage(result)
  } catch (error) {
    records.value = []
    errorMessage.value = resolveErrorMessage(error, '文献列表加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

/** 关键字防抖 300ms，避免每次输入都请求 */
let keywordTimer = 0
watch(keyword, () => {
  window.clearTimeout(keywordTimer)
  keywordTimer = window.setTimeout(() => {
    pageNum.value = 1
    void loadPapers()
  }, 300)
})

onMounted(loadPapers)
onBeforeUnmount(() => window.clearTimeout(keywordTimer))

function handlePageChange(value: number): void {
  // 切换每页条数时组件会同时触发 current-change，页码一致则跳过避免重复请求
  if (value === pageNum.value) {
    return
  }
  pageNum.value = value
  void loadPapers()
}

function handleSizeChange(value: number): void {
  pageSize.value = value
  pageNum.value = 1
  void loadPapers()
}

function openReader(paper: GlobalPaperItem): void {
  if (paper.parseStatus !== 'COMPLETED') {
    ElMessage.warning('文献解析完成后才能阅读')
    return
  }
  void router.push({ name: 'literature-read', params: { paperId: paper.id } })
}

function openDetail(paper: GlobalPaperItem): void {
  void router.push({ name: 'literature-detail', params: { paperId: paper.id } })
}

function openLink(paper: GlobalPaperItem): void {
  linkingPaper.value = paper
  linkVisible.value = true
}

/** 只有解析完成的文献可参与对比；选满 4 篇后其余行禁用勾选 */
function canSelectRow(row: GlobalPaperItem): boolean {
  if (row.parseStatus !== 'COMPLETED') {
    return false
  }
  if (selectedPapers.value.length < MAX_COMPARE_COUNT) {
    return true
  }
  return selectedPapers.value.some((paper) => paper.id === row.id)
}

function handleSelectionChange(rows: GlobalPaperItem[]): void {
  selectedPapers.value = rows
}

function openCompare(): void {
  if (selectedPapers.value.length < MIN_COMPARE_COUNT) {
    ElMessage.warning(`请至少选择 ${MIN_COMPARE_COUNT} 篇文献`)
    return
  }
  compareVisible.value = true
}
</script>

<template>
  <section class="global-literature">
    <header class="page-header">
      <div>
        <h2 class="page-title">文献总览</h2>
        <p class="page-desc">
          汇总你名下项目关联的文献，元数据由所有关联项目共享。日常阅读与管理请从「项目 → 文献」进入；
          本页用于跨项目检索与把同一篇文献关联到多个项目。
        </p>
      </div>
    </header>

    <el-card shadow="never" class="list-card">
      <div class="toolbar">
        <el-input v-model="keyword" class="toolbar-search" placeholder="搜索文献标题" clearable />
        <div class="toolbar-actions">
          <span class="toolbar-hint">
            已选 {{ selectedPapers.length }} / {{ MAX_COMPARE_COUNT }} 篇（2-4 篇可对比，仅已解析文献可选）
          </span>
          <el-button type="primary" plain size="small" @click="openCompare">
            对比所选
          </el-button>
        </div>
      </div>

      <StateWrapper :loading="loading" :error="errorMessage" :empty="isEmpty" @retry="loadPapers">
        <template #loading>
          <LoadingSkeleton :rows="6" />
        </template>
        <template #error>
          <ErrorState :message="errorMessage" @retry="loadPapers" />
        </template>
        <template #empty>
          <EmptyState
            title="暂无文献"
            description="在项目文献页上传 PDF 并完成解析后，文献会自动出现在这里"
          />
        </template>
        <el-table
          ref="tableRef"
          :data="records"
          row-key="id"
          stripe
          @selection-change="handleSelectionChange"
        >
          <el-table-column type="selection" width="48" :selectable="canSelectRow" fixed />
          <el-table-column label="标题" min-width="240" show-overflow-tooltip>
            <template #default="{ row }">
              <div class="title-cell">
                <span class="title-text">{{ row.title }}</span>
                <el-tag
                  v-if="row.metadataSource === 'ZOTERO'"
                  size="small"
                  type="success"
                  effect="plain"
                  data-feature="paper.source.zotero"
                >
                  Zotero
                </el-tag>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="作者" min-width="140" show-overflow-tooltip>
            <template #default="{ row }">{{ joinAuthors(row.authors) }}</template>
          </el-table-column>
          <el-table-column label="年份" width="80">
            <template #default="{ row }">{{ row.publicationYear ?? '—' }}</template>
          </el-table-column>
          <el-table-column label="期刊" min-width="150" show-overflow-tooltip>
            <template #default="{ row }">{{ row.journal || '—' }}</template>
          </el-table-column>
          <el-table-column label="解析状态" width="100">
            <template #default="{ row }">
              <StatusTag :status="row.parseStatus" />
            </template>
          </el-table-column>
          <el-table-column label="页数" width="80">
            <template #default="{ row }">{{ row.pageCount ?? '—' }}</template>
          </el-table-column>
          <el-table-column label="关联项目" width="100">
            <template #default="{ row }">{{ row.projectCount }} 个</template>
          </el-table-column>
          <el-table-column label="创建时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="240" fixed="right">
            <template #default="{ row }">
              <el-tooltip
                :disabled="row.parseStatus === 'COMPLETED'"
                content="解析完成后可阅读"
                placement="top"
              >
                <span class="action-wrap">
                  <el-button
                    link
                    type="primary"
                    :disabled="row.parseStatus !== 'COMPLETED'"
                    @click="openReader(row)"
                  >
                    阅读
                  </el-button>
                </span>
              </el-tooltip>
              <el-button link type="primary" @click="openDetail(row)">详情</el-button>
              <el-button link type="primary" @click="openLink(row)">关联到项目</el-button>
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

    <LinkPaperDialog v-model:visible="linkVisible" :paper="linkingPaper" @linked="loadPapers" />
    <PaperCompareDialog v-model:visible="compareVisible" :papers="selectedPapers" />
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

.title-cell {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.title-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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

.list-card {
  border-radius: var(--radius-lg);
}

.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.toolbar-search {
  width: 280px;
}

.toolbar-actions {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-left: auto;
}

.toolbar-hint {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

/* 禁用态按钮不触发鼠标事件，需要外层容器承载提示 */
.action-wrap {
  display: inline-flex;
  margin-right: var(--space-3);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-4);
}
</style>
