<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchProjectPapers } from '@/api/paper'
import { fetchProjects } from '@/api/project'
import { deleteReport, fetchReports, generateReport } from '@/api/report'
import { isApiError } from '@/request/error'
import type { ProjectPaperItem } from '@/types/paper'
import type { Project } from '@/types/project'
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

const projects = ref<Project[]>([])
const projectsLoading = ref(false)
const projectError = ref('')
const selectedProjectId = ref<number | null>(null)
const projectPapers = ref<ProjectPaperItem[]>([])
const papersLoading = ref(false)
const paperError = ref('')
const generateType = ref<ReportType>('PAPER_ANALYSIS')
const selectedPaperId = ref<number | null>(null)
const selectedCompareIds = ref<number[]>([])
const generating = ref(false)
const generateError = ref('')

const canGenerate = computed(() => {
  if (generating.value || selectedProjectId.value === null) {
    return false
  }
  if (generateType.value === 'PAPER_ANALYSIS') {
    return selectedPaperId.value !== null
  }
  return selectedCompareIds.value.length >= 2 && selectedCompareIds.value.length <= 4
})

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

async function loadProjects(): Promise<void> {
  projectsLoading.value = true
  projectError.value = ''
  try {
    const result = await fetchProjects({ pageNum: 1, pageSize: 100 })
    projects.value = result.records
  } catch (error) {
    projects.value = []
    projectError.value = messageOf(error, '项目列表加载失败，请稍后重试')
  } finally {
    projectsLoading.value = false
  }
}

async function loadProjectPapers(projectId: number): Promise<ProjectPaperItem[]> {
  const all: ProjectPaperItem[] = []
  let currentPage = 1
  while (currentPage <= 20) {
    const result = await fetchProjectPapers(projectId, { pageNum: currentPage, pageSize: 100 })
    all.push(...result.records)
    if (all.length >= result.total || result.records.length === 0) {
      break
    }
    currentPage += 1
  }
  return all
}

async function handleProjectChange(): Promise<void> {
  selectedPaperId.value = null
  selectedCompareIds.value = []
  generateError.value = ''
  projectPapers.value = []
  paperError.value = ''
  const projectId = selectedProjectId.value
  if (projectId === null) {
    return
  }
  papersLoading.value = true
  try {
    projectPapers.value = await loadProjectPapers(projectId)
  } catch (error) {
    paperError.value = messageOf(error, '项目文献加载失败，请稍后重试')
  } finally {
    papersLoading.value = false
  }
}

function handleGenerateTypeChange(): void {
  selectedPaperId.value = null
  selectedCompareIds.value = []
  generateError.value = ''
}

function handleCompareCheck(paperId: number, checked: unknown): void {
  if (Boolean(checked)) {
    if (selectedCompareIds.value.includes(paperId)) {
      return
    }
    if (selectedCompareIds.value.length >= 4) {
      ElMessage.warning('多文献比较最多选择 4 篇文献')
      return
    }
    selectedCompareIds.value = [...selectedCompareIds.value, paperId]
  } else {
    selectedCompareIds.value = selectedCompareIds.value.filter((id) => id !== paperId)
  }
}

async function handleGenerate(): Promise<void> {
  if (!canGenerate.value || selectedProjectId.value === null) {
    return
  }
  const paperIds =
    generateType.value === 'PAPER_ANALYSIS'
      ? [selectedPaperId.value as number]
      : [...selectedCompareIds.value]
  generating.value = true
  generateError.value = ''
  try {
    const report = await generateReport({
      projectId: selectedProjectId.value,
      reportType: generateType.value,
      paperIds,
    })
    ElMessage.success('分析报告已生成')
    await loadReports()
    void router.push({ name: 'report-detail', params: { id: report.id } })
  } catch (error) {
    generateError.value = messageOf(error, '分析报告生成失败，请稍后重试')
  } finally {
    generating.value = false
  }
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

onMounted(() => {
  void loadReports()
  void loadProjects()
})
</script>

<template>
  <section class="report-page">
    <header class="page-header">
      <h2 class="page-title">分析报告</h2>
      <p class="page-desc">
        选择项目和文献后主动生成单篇分析或多文献比较报告，生成后可编辑、批注、查看历史版本并导出。
      </p>
    </header>

    <el-card shadow="never" class="generate-card">
      <template #header>
        <div class="generate-header">
          <span class="generate-title">生成分析报告</span>
          <span class="generate-hint">先选择项目，再选择单篇论文或勾选多篇论文，点击生成按钮</span>
        </div>
      </template>
      <div class="generate-form">
        <div class="generate-field">
          <label>报告类型</label>
          <el-radio-group v-model="generateType" @change="handleGenerateTypeChange">
            <el-radio-button value="PAPER_ANALYSIS">单篇文献分析</el-radio-button>
            <el-radio-button value="PAPER_COMPARE">多文献比较</el-radio-button>
          </el-radio-group>
        </div>

        <div class="generate-field">
          <label>选择项目</label>
          <el-select
            v-model="selectedProjectId"
            filterable
            placeholder="请选择项目"
            :loading="projectsLoading"
            class="generate-select"
            @change="handleProjectChange"
          >
            <el-option
              v-for="project in projects"
              :key="project.id"
              :label="project.name"
              :value="project.id"
            />
          </el-select>
          <span v-if="projectError" class="generate-error">{{ projectError }}</span>
          <span v-else-if="!projectsLoading && projects.length === 0" class="generate-hint">
            暂无项目，请先在工作台创建项目并上传文献
          </span>
        </div>

        <div v-if="selectedProjectId !== null" class="generate-field generate-field-wide">
          <label>{{ generateType === 'PAPER_ANALYSIS' ? '选择论文' : '勾选论文（2–4 篇）' }}</label>
          <template v-if="generateType === 'PAPER_ANALYSIS'">
            <span class="generate-hint">
              单篇报告直接汇总该论文已有的知识图谱与你的阅读批注生成，不再重新分析文章。
            </span>
            <el-select
              v-model="selectedPaperId"
              filterable
              placeholder="请选择已解析完成的论文"
              :loading="papersLoading"
              class="generate-select"
            >
              <el-option
                v-for="paper in projectPapers"
                :key="paper.paperId"
                :label="paper.title"
                :value="paper.paperId"
                :disabled="paper.parseStatus !== 'COMPLETED'"
              >
                <div class="paper-option">
                  <span class="paper-option-title">{{ paper.title }}</span>
                  <span class="paper-option-meta">
                    {{
                      paper.parseStatus === 'COMPLETED'
                        ? paper.publicationYear
                          ? `需已生成图谱 · ${paper.publicationYear} 年`
                          : '需已生成图谱'
                        : '未解析完成'
                    }}
                  </span>
                </div>
              </el-option>
            </el-select>
            <span v-if="paperError" class="generate-error">{{ paperError }}</span>
            <span v-else-if="!papersLoading && projectPapers.length === 0" class="generate-hint">
              当前项目暂无文献
            </span>
          </template>
          <template v-else>
            <div class="paper-checklist">
              <div class="paper-checklist-head">
                <span>仅已解析完成的论文可参与比较</span>
                <span>已选 {{ selectedCompareIds.length }} / 4</span>
              </div>
              <div v-if="papersLoading" class="paper-checklist-state">正在加载项目文献…</div>
              <div v-else-if="paperError" class="generate-error">{{ paperError }}</div>
              <div v-else-if="projectPapers.length === 0" class="paper-checklist-state">
                当前项目暂无文献
              </div>
              <div v-else class="paper-check-list">
                <label
                  v-for="paper in projectPapers"
                  :key="paper.paperId"
                  class="paper-check-item"
                  :class="{ 'is-disabled': paper.parseStatus !== 'COMPLETED' }"
                >
                  <el-checkbox
                    :model-value="selectedCompareIds.includes(paper.paperId)"
                    :disabled="
                      paper.parseStatus !== 'COMPLETED' ||
                      (!selectedCompareIds.includes(paper.paperId) &&
                        selectedCompareIds.length >= 4)
                    "
                    @change="handleCompareCheck(paper.paperId, $event)"
                  />
                  <span class="paper-check-title">{{ paper.title }}</span>
                  <span class="paper-check-meta">
                    {{
                      paper.parseStatus === 'COMPLETED'
                        ? paper.publicationYear
                          ? `${paper.publicationYear} 年`
                          : '已解析'
                        : '未解析完成'
                    }}
                  </span>
                </label>
              </div>
            </div>
          </template>
        </div>

        <div class="generate-actions">
          <el-button
            type="primary"
            :loading="generating"
            :disabled="!canGenerate"
            @click="handleGenerate"
          >
            {{ generating ? '生成中…' : '生成报告' }}
          </el-button>
          <span v-if="generateError" class="generate-error">{{ generateError }}</span>
        </div>
      </div>
    </el-card>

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
          description="在文献详情页生成结构化摘要或比较多篇文献后，报告会自动出现在这里"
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

.generate-header {
  display: flex;
  align-items: baseline;
  gap: var(--space-2);
  flex-wrap: wrap;
}

.generate-title {
  font-size: var(--font-size-md);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.generate-form {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.generate-field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.generate-field > label {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.generate-select {
  width: 100%;
  max-width: 480px;
}

.generate-field-wide {
  width: 100%;
}

.paper-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.paper-option-title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.paper-option-meta {
  flex-shrink: 0;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.paper-checklist {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-2);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background-color: var(--color-bg-subtle);
}

.paper-checklist-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.paper-checklist-state {
  padding: var(--space-2) 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.paper-check-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  max-height: 240px;
  overflow-y: auto;
}

.paper-check-item {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 4px 6px;
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.paper-check-item:hover {
  background-color: var(--color-bg-surface);
}

.paper-check-item.is-disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.paper-check-title {
  min-width: 0;
  flex: 1;
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.paper-check-meta {
  flex-shrink: 0;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.generate-actions {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  flex-wrap: wrap;
}

.generate-error {
  font-size: var(--font-size-2xs);
  color: var(--color-danger);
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
