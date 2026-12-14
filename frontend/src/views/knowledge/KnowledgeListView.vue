<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { deleteKnowledge, fetchGlobalKnowledge } from '@/api/knowledge'
import { fetchProjects } from '@/api/project'
import { isApiError } from '@/request/error'
import { usePagination } from '@/composables/usePagination'
import { useKnowledgeSourceCounts } from '@/composables/useKnowledgeSourceCounts'
import type { KnowledgeItem, KnowledgeReviewStatus, KnowledgeType } from '@/types/knowledge'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import KnowledgeFilterBar from '@/components/knowledge/KnowledgeFilterBar.vue'
import KnowledgeTable from '@/components/knowledge/KnowledgeTable.vue'
import KnowledgeFormDialog from '@/components/knowledge/KnowledgeFormDialog.vue'

/** 个人项目量远小于 100，一次取满用于展示所属项目名称 */
const PROJECT_PAGE_SIZE = 100

const router = useRouter()

const records = ref<KnowledgeItem[]>([])
const loading = ref(true)
const errorMessage = ref('')
const keyword = ref('')
const knowledgeType = ref<KnowledgeType | ''>('')
const reviewStatus = ref<KnowledgeReviewStatus | ''>('')
/** 项目筛选：0 表示全部项目 */
const projectFilterId = ref(0)
const projectOptions = ref<Array<{ id: number; name: string }>>([])
const projectNames = ref<Record<number, string>>({})
const formVisible = ref(false)
const editingItem = ref<KnowledgeItem | null>(null)

const { pageNum, pageSize, total, applyPage } = usePagination()
const { sourceCounts, loadSourceCounts } = useKnowledgeSourceCounts()

const isEmpty = computed(
  () => !loading.value && !errorMessage.value && records.value.length === 0,
)
const hasFilter = computed(
  () =>
    keyword.value.trim() !== '' ||
    knowledgeType.value !== '' ||
    reviewStatus.value !== '' ||
    projectFilterId.value !== 0,
)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

/** 知识列表响应不含项目名称，用项目列表补一张 id → 名称的映射 */
async function loadProjectNames(): Promise<void> {
  try {
    const result = await fetchProjects({ pageNum: 1, pageSize: PROJECT_PAGE_SIZE })
    const mapping: Record<number, string> = {}
    result.records.forEach((project) => {
      mapping[project.id] = project.name
    })
    projectNames.value = mapping
    projectOptions.value = result.records.map((project) => ({
      id: project.id,
      name: project.name,
    }))
  } catch {
    projectNames.value = {}
    projectOptions.value = []
  }
}

async function loadKnowledge(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchGlobalKnowledge({
      keyword: keyword.value,
      knowledgeType: knowledgeType.value,
      reviewStatus: reviewStatus.value,
      projectId: projectFilterId.value || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    records.value = result.records
    applyPage(result)
    void loadSourceCounts(result.records)
  } catch (error) {
    records.value = []
    errorMessage.value = resolveErrorMessage(error, '知识列表加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

watch([keyword, knowledgeType, reviewStatus, projectFilterId], () => {
  pageNum.value = 1
  void loadKnowledge()
})

onMounted(() => {
  void loadProjectNames()
  void loadKnowledge()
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

function openDetail(knowledgeId: number): void {
  void router.push({ name: 'knowledge-detail', params: { id: knowledgeId } })
}

function openEdit(item: KnowledgeItem): void {
  editingItem.value = item
  formVisible.value = true
}

function handleSaved(): void {
  void loadKnowledge()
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
  <section class="global-knowledge">
    <header class="page-header">
      <div>
        <p class="page-eyebrow">Knowledge</p>
        <h2 class="page-title">知识库</h2>
        <p class="page-desc">
          汇总你名下项目的全部知识条目；待审核知识暂不参与 AI 检索，通过后才进入检索范围。
        </p>
      </div>
      <div class="header-links">
        <RouterLink to="/graph" class="header-link">知识图谱</RouterLink>
        <RouterLink to="/insights" class="header-link">科研空白</RouterLink>
      </div>
    </header>

    <el-card shadow="never" class="list-card">
      <KnowledgeFilterBar
        v-model:keyword="keyword"
        v-model:knowledge-type="knowledgeType"
        v-model:review-status="reviewStatus"
        v-model:project-id="projectFilterId"
        :projects="projectOptions"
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
            :title="hasFilter ? '当前筛选条件下没有知识条目' : '暂无知识条目'"
            :description="
              hasFilter
                ? '可清空关键字或调整项目、类型、审核状态后重试'
                : '进入项目工作台的「知识库」页，通过 AI 抽取或手工新建生成知识'
            "
          />
        </template>
        <KnowledgeTable
          :records="records"
          :source-counts="sourceCounts"
          :project-names="projectNames"
          show-project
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
      :project-id="editingItem ? editingItem.projectId : 0"
      :item="editingItem"
      @saved="handleSaved"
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

.header-links {
  display: flex;
  gap: var(--space-2);
}

.header-link {
  padding: var(--space-1) var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.header-link:hover {
  color: var(--color-text-primary);
  border-color: var(--color-border-strong);
}

.page-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.list-card {
  border-radius: var(--radius-lg);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-4);
}
</style>
