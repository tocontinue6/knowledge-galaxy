<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { deleteKnowledge, fetchProjectKnowledge } from '@/api/knowledge'
import { fetchKnowledgeBaseOverview } from '@/api/projectGraph'
import { isApiError } from '@/request/error'
import type { KnowledgeBaseOverview } from '@/types/projectGraph'
import { usePagination } from '@/composables/usePagination'
import type { KnowledgeItem, KnowledgeReviewStatus, KnowledgeType } from '@/types/knowledge'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import KnowledgeFilterBar from '@/components/knowledge/KnowledgeFilterBar.vue'
import KnowledgeTable from '@/components/knowledge/KnowledgeTable.vue'
import KnowledgeFormDialog from '@/components/knowledge/KnowledgeFormDialog.vue'
import KnowledgeExtractDialog from './components/KnowledgeExtractDialog.vue'
import RetrievalDebugDialog from './components/RetrievalDebugDialog.vue'

const route = useRoute()
const router = useRouter()

const projectId = computed(() => Number(route.params.id ?? 0))

const records = ref<KnowledgeItem[]>([])
const loading = ref(true)
const errorMessage = ref('')
const overview = ref<KnowledgeBaseOverview | null>(null)

const KNOWLEDGE_STATUS_LABELS: Record<string, string> = {
  EMPTY: '暂无知识',
  COLLECTING: '积累中',
  PROCESSING: '处理中',
  READY: '可用于图谱',
}
const overviewStatusLabel = computed(() =>
  overview.value ? KNOWLEDGE_STATUS_LABELS[overview.value.knowledgeStatus] ?? overview.value.knowledgeStatus : '',
)

async function loadOverview(): Promise<void> {
  try {
    overview.value = await fetchKnowledgeBaseOverview(projectId.value)
  } catch {
    overview.value = null
  }
}
const keyword = ref('')
const knowledgeType = ref<KnowledgeType | ''>('')
const reviewStatus = ref<KnowledgeReviewStatus | ''>('')
const formVisible = ref(false)
const editingItem = ref<KnowledgeItem | null>(null)
const extractVisible = ref(false)
/** 检索调试面板仅开发环境可见 */
const isDev = import.meta.env.DEV
const retrievalVisible = ref(false)

const { pageNum, pageSize, total, applyPage } = usePagination()

const isEmpty = computed(
  () => !loading.value && !errorMessage.value && records.value.length === 0,
)
const hasFilter = computed(
  () => keyword.value.trim() !== '' || knowledgeType.value !== '' || reviewStatus.value !== '',
)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadKnowledge(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchProjectKnowledge(projectId.value, {
      keyword: keyword.value,
      knowledgeType: knowledgeType.value,
      reviewStatus: reviewStatus.value,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    records.value = result.records
    applyPage(result)
  } catch (error) {
    records.value = []
    errorMessage.value = resolveErrorMessage(error, '知识列表加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

/** 筛选条件变化后回到第一页，避免停留在越界页码 */
watch([keyword, knowledgeType, reviewStatus], () => {
  pageNum.value = 1
  void loadKnowledge()
})

onMounted(() => {
  void loadKnowledge()
  void loadOverview()
})

function handlePageChange(value: number): void {
  if (value === pageNum.value) {
    return
  }
  pageNum.value = value
  void loadKnowledge()
}

function handleSizeChange(value: number): void {
  pageSize.value = value
  pageNum.value = 1
  void loadKnowledge()
}

function openCreate(): void {
  editingItem.value = null
  formVisible.value = true
}

function openEdit(item: KnowledgeItem): void {
  editingItem.value = item
  formVisible.value = true
}

function openDetail(knowledgeId: number): void {
  void router.push({
    name: 'knowledge-detail',
    params: { id: knowledgeId },
    query: { projectId: String(projectId.value) },
  })
}

function goGlobalKnowledge(): void {
  void router.push({ name: 'knowledge' })
}

function handleSaved(): void {
  void loadKnowledge()
}

/** 抽取完成：按新增条数给出提示，并强制回到待审核视图便于逐条确认 */
function handleExtracted(count: number): void {
  if (count > 0) {
    ElMessage.success(`已生成 ${count} 条候选知识，待审核`)
  } else if (count === 0) {
    ElMessage.success('抽取任务已完成，未发现新的候选知识')
  } else {
    ElMessage.success('任务已完成，请刷新列表查看候选知识')
  }
  if (reviewStatus.value === 'PENDING') {
    pageNum.value = 1
    void loadKnowledge()
    return
  }
  // 切到待审核视图由筛选 watcher 统一刷新，避免重复请求
  reviewStatus.value = 'PENDING'
}

async function handleRemove(item: KnowledgeItem): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确认删除知识「${item.title}」吗？删除后其来源证据一并失效，且不可恢复。`,
      '删除知识',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteKnowledge(item.id)
    ElMessage.success('已删除知识')
    // 删除当前页最后一条时回退一页，避免停留在空页
    if (records.value.length === 1 && pageNum.value > 1) {
      pageNum.value -= 1
    }
    await loadKnowledge()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除失败，请稍后重试'))
  }
}
</script>

<template>
  <section class="project-knowledge">
    <header class="page-header">
      <div>
        <p class="page-eyebrow">Knowledge Base</p>
        <h2 class="page-title">项目知识库</h2>
        <p class="page-desc">
          AI 抽取与手工录入的知识默认进入待审核，审核通过后才会参与 AI 检索。
        </p>
      </div>
      <div class="header-actions">
        <el-button data-feature="knowledge.base.project-graph" @click="router.push({ name: 'project-graph-overview', params: { id: projectId } })">
          项目图谱
        </el-button>
        <el-button @click="router.push({ name: 'project-graph', params: { id: projectId } })">
          单篇图谱
        </el-button>
        <el-button @click="router.push({ name: 'project-insights', params: { id: projectId } })">
          科研空白
        </el-button>
        <el-button @click="goGlobalKnowledge">全局知识库</el-button>
        <el-button v-if="isDev" @click="retrievalVisible = true">检索测试</el-button>
        <el-button @click="openCreate">手工新建</el-button>
        <el-button type="primary" @click="extractVisible = true">AI 抽取</el-button>
      </div>
    </header>

    <section v-if="overview" class="kb-overview" data-feature="knowledge.base.overview">
      <div class="kb-stat">
        <span class="kb-stat-label">已收录论文</span>
        <strong class="kb-stat-value">{{ overview.paperTotal }}</strong>
      </div>
      <div class="kb-stat">
        <span class="kb-stat-label">已解析</span>
        <strong class="kb-stat-value">{{ overview.parsedCount }}</strong>
      </div>
      <div class="kb-stat">
        <span class="kb-stat-label">已抽取知识</span>
        <strong class="kb-stat-value">{{ overview.extractedCount }}</strong>
      </div>
      <div class="kb-stat">
        <span class="kb-stat-label">知识点</span>
        <strong class="kb-stat-value">{{ overview.knowledgeCount }}</strong>
      </div>
      <div class="kb-stat">
        <span class="kb-stat-label">待审核</span>
        <strong class="kb-stat-value">{{ overview.pendingCount }}</strong>
      </div>
      <div class="kb-stat">
        <span class="kb-stat-label">单篇正式图谱</span>
        <strong class="kb-stat-value">{{ overview.formalGraphPaperCount }}</strong>
      </div>
      <div class="kb-stat is-status">
        <span class="kb-stat-label">知识库状态</span>
        <el-tag size="small" effect="plain">{{ overviewStatusLabel }}</el-tag>
      </div>
    </section>

    <el-card shadow="never" class="list-card">
      <KnowledgeFilterBar
        v-model:keyword="keyword"
        v-model:knowledge-type="knowledgeType"
        v-model:review-status="reviewStatus"
      />

      <StateWrapper :loading="loading" :error="errorMessage" :empty="isEmpty" @retry="loadKnowledge">
        <template #loading>
          <LoadingSkeleton :rows="6" />
        </template>
        <template #error>
          <ErrorState :message="errorMessage" @retry="loadKnowledge" />
        </template>
        <template #empty>
          <EmptyState
            :title="hasFilter ? '当前筛选条件下没有知识条目' : '本项目暂无知识'"
            :description="
              hasFilter
                ? '可清空关键字或调整类型、审核状态后重试'
                : '点击右上角「AI 抽取」从已解析文献生成候选知识，或使用「手工新建」录入'
            "
          />
        </template>
        <KnowledgeTable
          :records="records"
          @view="openDetail"
          @edit="openEdit"
          @remove="handleRemove"
        />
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

    <KnowledgeFormDialog
      v-model:visible="formVisible"
      :project-id="projectId"
      :item="editingItem"
      @saved="handleSaved"
    />
    <KnowledgeExtractDialog
      v-model:visible="extractVisible"
      :project-id="projectId"
      @completed="handleExtracted"
    />
    <RetrievalDebugDialog v-if="isDev" v-model:visible="retrievalVisible" :project-id="projectId" />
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
  font-family: var(--font-family-display);
  font-size: var(--font-size-2xl);
  color: var(--color-text-primary);
}

.page-eyebrow {
  margin: 0 0 var(--space-1);
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.page-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.header-actions {
  display: flex;
  flex: none;
  flex-wrap: wrap;
  justify-content: flex-end;
  align-items: center;
  gap: var(--space-2);
}

.list-card {
  border-radius: var(--radius-lg);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-4);
}

.kb-overview {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.kb-stat {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 108px;
  padding: 10px 14px;
  border: 1px solid var(--color-border-subtle);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
}

.kb-stat.is-status {
  justify-content: center;
  gap: 6px;
}

.kb-stat-label {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.kb-stat-value {
  font-size: var(--font-size-lg);
  color: var(--color-text-primary);
}
</style>
