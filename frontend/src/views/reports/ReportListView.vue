<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { deleteReport, fetchReports } from '@/api/report'
import { isApiError } from '@/request/error'
import type { AnalysisReport, ReportType } from '@/types/report'
import { REPORT_TYPE_LABELS } from '@/types/report'
import { formatDateTime } from '@/utils/format'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StateWrapper from '@/components/common/StateWrapper.vue'

const router = useRouter()
const PAGE_SIZE = 10

const TYPE_FILTERS: Array<{ value: ReportType | ''; label: string }> = [
  { value: '', label: '全部' },
  { value: 'PAPER_ANALYSIS', label: '单篇文献分析' },
  { value: 'PAPER_COMPARE', label: '多文献比较' },
  { value: 'LEARNING_PATH', label: '学习路径' },
]

const loading = ref(true)
const errorMessage = ref('')
const reports = ref<AnalysisReport[]>([])
const typeFilter = ref<ReportType | ''>('')
const pageNum = ref(1)
const total = ref(0)
const deletingId = ref<number | null>(null)

const isEmpty = computed(
  () => !loading.value && !errorMessage.value && reports.value.length === 0,
)

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadReports(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchReports({
      type: typeFilter.value,
      pageNum: pageNum.value,
      pageSize: PAGE_SIZE,
    })
    reports.value = result.records
    total.value = result.total
  } catch (error) {
    reports.value = []
    total.value = 0
    errorMessage.value = messageOf(error, '分析报告加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function handleFilterChange(): void {
  pageNum.value = 1
  void loadReports()
}

function openReport(row: AnalysisReport): void {
  void router.push({ name: 'report-detail', params: { id: row.id } })
}

async function handleDelete(row: AnalysisReport): Promise<void> {
  try {
    await ElMessageBox.confirm(`删除报告「${row.title}」后不可恢复，确认删除？`, '删除报告', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  deletingId.value = row.id
  try {
    await deleteReport(row.id)
    ElMessage.success('报告已删除')
    if (reports.value.length === 1 && pageNum.value > 1) {
      pageNum.value -= 1
    }
    await loadReports()
  } catch (error) {
    ElMessage.error(messageOf(error, '删除失败，请稍后重试'))
  } finally {
    deletingId.value = null
  }
}

onMounted(loadReports)
</script>

<template>
  <section class="report-page">
    <header class="page-header">
      <h2 class="page-title">分析报告</h2>
      <p class="page-desc">
        AI 完成文献分析、多文献比较或学习路径后会自动归档到这里，可编辑、批注、查看历史版本并导出。
      </p>
    </header>

    <div class="toolbar">
      <el-radio-group v-model="typeFilter" @change="handleFilterChange">
        <el-radio-button
          v-for="filter in TYPE_FILTERS"
          :key="filter.value"
          :value="filter.value"
        >
          {{ filter.label }}
        </el-radio-button>
      </el-radio-group>
      <el-button :loading="loading" @click="loadReports">刷新</el-button>
    </div>

    <StateWrapper
      :loading="loading"
      :error="errorMessage"
      :empty="isEmpty"
      @retry="loadReports"
    >
      <template #loading>
        <LoadingSkeleton :rows="5" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadReports" />
      </template>
      <template #empty>
        <EmptyState
          title="暂无分析报告"
          description="在文献详情页生成结构化摘要、比较多篇文献，或生成学习路径后，报告会自动出现在这里"
        />
      </template>

      <el-table :data="reports" size="small" row-key="id">
        <el-table-column label="报告标题" min-width="260" show-overflow-tooltip>
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="openReport(row)">
              {{ row.title }}
            </el-link>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="130">
          <template #default="{ row }">
            <el-tag size="small" type="info">{{ REPORT_TYPE_LABELS[row.reportType as ReportType] }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="version" label="版本" width="80">
          <template #default="{ row }">v{{ row.version }}</template>
        </el-table-column>
        <el-table-column label="模型" width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.modelName || '-' }}</template>
        </el-table-column>
        <el-table-column label="更新时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openReport(row)">查看</el-button>
            <el-button
              link
              type="danger"
              :loading="deletingId === row.id"
              @click="handleDelete(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="total > PAGE_SIZE" class="pagination">
        <el-pagination
          v-model:current-page="pageNum"
          :page-size="PAGE_SIZE"
          :total="total"
          layout="prev, pager, next, total"
          @current-change="loadReports"
        />
      </div>
    </StateWrapper>
  </section>
</template>

<style scoped>
.report-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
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

.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  flex-wrap: wrap;
}

.pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-3);
}
</style>
