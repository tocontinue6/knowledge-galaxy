<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchProjectPapers, unlinkProjectPaper, updateProjectPaper } from '@/api/paper'
import { isApiError } from '@/request/error'
import { usePagination } from '@/composables/usePagination'
import type { PaperReadingStatus, ProjectPaperItem } from '@/types/paper'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import PaperTagsDialog from './components/PaperTagsDialog.vue'
import PaperImportDialog from '@/views/literature/components/PaperImportDialog.vue'

interface ReadingStatusOption {
  label: string
  value: PaperReadingStatus
}

/** 阅读状态展示文案，值与后端 readingStatus 枚举一致 */
const READING_STATUS_LABELS: Record<PaperReadingStatus, string> = {
  UNREAD: '未读',
  READING: '阅读中',
  READ: '已读',
}

const READING_STATUS_TONES: Record<PaperReadingStatus, 'info' | 'warning' | 'success'> = {
  UNREAD: 'info',
  READING: 'warning',
  READ: 'success',
}

const READING_STATUS_OPTIONS: ReadingStatusOption[] = [
  { label: '未读', value: 'UNREAD' },
  { label: '阅读中', value: 'READING' },
  { label: '已读', value: 'READ' },
]

const route = useRoute()
const router = useRouter()

const projectId = computed(() => Number(route.params.id ?? 0))

const importVisible = ref(false)

const records = ref<ProjectPaperItem[]>([])
const loading = ref(true)
const errorMessage = ref('')
const keyword = ref('')
const readingStatus = ref<PaperReadingStatus | ''>('')
const favoriteOnly = ref(false)
const tagsVisible = ref(false)
const editingPaper = ref<ProjectPaperItem | null>(null)
/** 正在切换收藏的文献，用于按钮 loading，避免重复点击 */
const favoritePendingId = ref<number | null>(null)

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

function readingStatusLabel(status: PaperReadingStatus): string {
  return READING_STATUS_LABELS[status]
}

function readingStatusTone(status: PaperReadingStatus): 'info' | 'warning' | 'success' {
  return READING_STATUS_TONES[status]
}

async function loadPapers(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchProjectPapers(projectId.value, {
      keyword: keyword.value,
      readingStatus: readingStatus.value,
      favorite: favoriteOnly.value,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    records.value = result.records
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

watch([readingStatus, favoriteOnly], () => {
  pageNum.value = 1
  void loadPapers()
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

function goGlobalLiterature(): void {
  void router.push({ name: 'literature' })
}

function openMetadata(paper: ProjectPaperItem): void {
  void router.push({ name: 'literature-detail', params: { paperId: paper.paperId } })
}

/** 进入阅读器时带上项目与阅读状态，供阅读器回写进度与首次阅读状态 */
function openReader(paper: ProjectPaperItem): void {
  if (paper.parseStatus !== 'COMPLETED') {
    ElMessage.warning('文献解析完成后才能阅读')
    return
  }
  void router.push({
    name: 'literature-read',
    params: { paperId: paper.paperId },
    query: { projectId: String(projectId.value), readingStatus: paper.readingStatus },
  })
}

async function toggleFavorite(paper: ProjectPaperItem): Promise<void> {
  if (favoritePendingId.value !== null) {
    return
  }
  favoritePendingId.value = paper.paperId
  try {
    await updateProjectPaper(projectId.value, paper.paperId, { isFavorite: !paper.isFavorite })
    ElMessage.success(paper.isFavorite ? '已取消收藏' : '已收藏')
    await loadPapers()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '操作失败，请稍后重试'))
  } finally {
    favoritePendingId.value = null
  }
}

function openTags(paper: ProjectPaperItem): void {
  editingPaper.value = paper
  tagsVisible.value = true
}

/** 解除关联只删除本项目的关联记录，文献与其他项目的关联保持不变 */
async function handleUnlink(paper: ProjectPaperItem): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确认将「${paper.title}」从本项目移除吗？只解除本项目关联，文献仍保留在其他项目，阅读状态与标签也只影响本项目。`,
      '解除关联',
      { type: 'warning', confirmButtonText: '解除关联', cancelButtonText: '取消' },
    )
  } catch {
    return
  }

  try {
    await unlinkProjectPaper(projectId.value, paper.paperId)
    ElMessage.success('已解除关联')
    // 解除当前页最后一条时回退一页，避免停留在空页
    if (records.value.length === 1 && pageNum.value > 1) {
      pageNum.value -= 1
    }
    await loadPapers()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '解除关联失败，请稍后重试'))
  }
}
</script>

<template>
  <section class="project-literature">
    <header class="page-header">
      <div>
        <h2 class="page-title">项目文献</h2>
        <p class="page-desc">阅读状态、标签与收藏只在本项目生效，文献元数据由所有关联项目共享。</p>
      </div>
      <div class="header-actions">
        <el-button @click="goGlobalLiterature">从全局文献关联</el-button>
        <el-button type="primary" @click="importVisible = true">导入文献</el-button>
      </div>
    </header>

    <el-card shadow="never" class="list-card">
      <div class="toolbar">
        <el-input
          v-model="keyword"
          class="toolbar-search"
          placeholder="搜索文献标题"
          clearable
        />
        <el-select v-model="readingStatus" class="toolbar-status" placeholder="全部阅读状态" clearable>
          <el-option
            v-for="option in READING_STATUS_OPTIONS"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
        <el-checkbox v-model="favoriteOnly">仅看收藏</el-checkbox>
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
            title="本项目暂无文献"
            description="可在「全局文献」中选择文献关联到本项目，或先在「项目资料」上传 PDF 自动生成文献"
          />
        </template>
        <el-table :data="records" stripe>
          <el-table-column prop="title" label="标题" min-width="220" show-overflow-tooltip />
          <el-table-column label="作者" min-width="140" show-overflow-tooltip>
            <template #default="{ row }">{{ joinAuthors(row.authors) }}</template>
          </el-table-column>
          <el-table-column label="年份" width="80">
            <template #default="{ row }">{{ row.publicationYear ?? '—' }}</template>
          </el-table-column>
          <el-table-column label="期刊" min-width="150" show-overflow-tooltip>
            <template #default="{ row }">{{ row.journal || '—' }}</template>
          </el-table-column>
          <el-table-column label="阅读状态" width="100">
            <template #default="{ row }">
              <el-tag :type="readingStatusTone(row.readingStatus)" size="small" effect="light">
                {{ readingStatusLabel(row.readingStatus) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="标签" min-width="140" show-overflow-tooltip>
            <template #default="{ row }">{{ row.tags.length > 0 ? row.tags.join('、') : '—' }}</template>
          </el-table-column>
          <el-table-column label="收藏" width="90">
            <template #default="{ row }">
              <el-tag :type="row.isFavorite ? 'warning' : 'info'" size="small" effect="light">
                {{ row.isFavorite ? '已收藏' : '未收藏' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="页数" width="80">
            <template #default="{ row }">{{ row.pageCount ?? '—' }}</template>
          </el-table-column>
          <el-table-column label="解析状态" width="100">
            <template #default="{ row }">
              <StatusTag :status="row.parseStatus" />
            </template>
          </el-table-column>
          <el-table-column label="操作" width="330" fixed="right">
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
              <el-button link type="primary" @click="openMetadata(row)">编辑元数据</el-button>
              <el-button
                link
                type="primary"
                :loading="favoritePendingId === row.paperId"
                @click="toggleFavorite(row)"
              >
                {{ row.isFavorite ? '取消收藏' : '收藏' }}
              </el-button>
              <el-button link type="primary" @click="openTags(row)">标签</el-button>
              <el-button link type="danger" @click="handleUnlink(row)">解除关联</el-button>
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

    <PaperTagsDialog
      v-model:visible="tagsVisible"
      :project-id="projectId"
      :paper="editingPaper"
      @saved="loadPapers"
    />
    <PaperImportDialog
      v-model:visible="importVisible"
      :project-id="projectId"
      @imported="loadPapers"
    />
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

.header-actions {
  display: flex;
  flex: none;
  align-items: center;
  gap: var(--space-2);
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

.toolbar-status {
  width: 160px;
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
