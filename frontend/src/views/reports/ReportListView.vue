<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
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
const keyword = ref('')
const projectFilter = ref<number | null>(null)
const filterPopoverVisible = ref(false)
const typeCounts = ref<Record<ReportType | '', number | null>>({
  '': null,
  PAPER_ANALYSIS: null,
  PAPER_COMPARE: null,
})
const pageNum = ref(1)
const total = ref(0)
const deletingId = ref<number | null>(null)
let searchTimer: number | null = null

const isEmpty = computed(
  () => !loading.value && !errorMessage.value && reports.value.length === 0,
)
const hasActiveFilter = computed(() => projectFilter.value !== null)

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

async function loadReports(withCounts = true): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchReports({
      type: typeFilter.value,
      projectId: projectFilter.value,
      keyword: keyword.value,
      pageNum: pageNum.value,
      pageSize: PAGE_SIZE,
    })
    reports.value = result.records
    total.value = result.total
    if (withCounts) {
      void loadTypeCounts()
    }
  } catch (error) {
    reports.value = []
    total.value = 0
    errorMessage.value = messageOf(error, '分析报告加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

async function loadTypeCounts(): Promise<void> {
  try {
    const results = await Promise.all(
      TYPE_FILTERS.map((filter) =>
        fetchReports({
          type: filter.value,
          projectId: projectFilter.value,
          keyword: keyword.value,
          pageNum: 1,
          pageSize: 1,
        }),
      ),
    )
    const next: Record<ReportType | '', number | null> = {
      '': null,
      PAPER_ANALYSIS: null,
      PAPER_COMPARE: null,
    }
    TYPE_FILTERS.forEach((filter, index) => {
      next[filter.value] = results[index]?.total ?? 0
    })
    typeCounts.value = next
  } catch {
    // 分类计数只用于列表页签展示，加载失败不影响报告列表主流程
  }
}

function selectTypeFilter(value: ReportType | ''): void {
  if (typeFilter.value === value) {
    return
  }
  typeFilter.value = value
  handleFilterChange()
}

function handleFilterChange(): void {
  pageNum.value = 1
  void loadReports()
}

function handleKeywordInput(): void {
  if (searchTimer !== null) {
    window.clearTimeout(searchTimer)
  }
  searchTimer = window.setTimeout(() => {
    searchTimer = null
    pageNum.value = 1
    void loadReports()
  }, 320)
}

function handleProjectFilterChange(): void {
  filterPopoverVisible.value = false
  pageNum.value = 1
  void loadReports()
}

function resetFilters(): void {
  if (searchTimer !== null) {
    window.clearTimeout(searchTimer)
    searchTimer = null
  }
  const keywordChanged = keyword.value !== ''
  projectFilter.value = null
  keyword.value = ''
  pageNum.value = 1
  filterPopoverVisible.value = false
  if (keywordChanged || typeFilter.value !== '') {
    void loadReports()
  }
}

function handlePageChange(page: number): void {
  pageNum.value = page
  void loadReports(false)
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

function handleGenerateTypeChange(nextType: ReportType): void {
  if (generateType.value === nextType) {
    return
  }
  generateType.value = nextType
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

function handleMoreCommand(command: string, row: AnalysisReport): void {
  if (command === 'delete') {
    void handleDelete(row)
  }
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

onBeforeUnmount(() => {
  if (searchTimer !== null) {
    window.clearTimeout(searchTimer)
  }
})
</script>

<template>
  <section class="report-page">
    <section class="generate-card">
      <div class="generate-top">
        <div class="generate-block">
          <div class="field-label">
            <span class="label-accent"></span>
            报告类型
          </div>
          <div class="type-pills" role="group" aria-label="报告类型">
            <button
              type="button"
              class="type-pill"
              :class="{ 'is-active': generateType === 'PAPER_ANALYSIS' }"
              @click="handleGenerateTypeChange('PAPER_ANALYSIS')"
            >
              <svg class="pill-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                <path d="M3 12.5V8.5M8 12.5V4M13 12.5V6.5" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
              </svg>
              单篇文献分析
            </button>
            <button
              type="button"
              class="type-pill"
              :class="{ 'is-active': generateType === 'PAPER_COMPARE' }"
              @click="handleGenerateTypeChange('PAPER_COMPARE')"
            >
              <svg class="pill-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                <path d="M8 2.2 13.2 5 8 7.8 2.8 5 8 2.2Z" stroke="currentColor" stroke-width="1.2" stroke-linejoin="round" />
                <path d="M2.8 8 8 10.8 13.2 8M2.8 10.8 8 13.6l5.2-2.8" stroke="currentColor" stroke-width="1.2" stroke-linecap="round" stroke-linejoin="round" />
              </svg>
              多文献比较
            </button>
          </div>
        </div>

        <div class="generate-block project-block">
          <div class="field-label">选择项目</div>
          <el-select
            v-model="selectedProjectId"
            filterable
            placeholder="请选择项目"
            :loading="projectsLoading"
            class="project-select"
            @change="handleProjectChange"
          >
            <el-option
              v-for="project in projects"
              :key="project.id"
              :label="project.name"
              :value="project.id"
            />
          </el-select>
          <span v-if="projectError" class="generate-error block-hint">{{ projectError }}</span>
          <span v-else-if="!projectsLoading && projects.length === 0" class="generate-hint block-hint">
            暂无项目，请先在工作台创建项目并上传文献
          </span>
        </div>

        <div class="generate-submit">
          <button
            type="button"
            class="generate-btn"
            :disabled="!canGenerate || generating"
            @click="handleGenerate"
          >
            <svg class="pill-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
              <path d="M8 1.8 9.4 5.6 13.2 7 9.4 8.4 8 12.2 6.6 8.4 2.8 7l3.8-1.4L8 1.8Z" fill="currentColor" />
              <path d="M12.6 10.4 13.2 12l1.6.6-1.6.6-.6 1.6-.6-1.6-1.6-.6 1.6-.6.6-1.6Z" fill="currentColor" />
            </svg>
            {{ generating ? '生成中…' : '生成报告' }}
          </button>
        </div>
      </div>

      <span v-if="generateError" class="generate-error generate-error-row">{{ generateError }}</span>

      <div v-if="selectedProjectId !== null" class="generate-papers">
        <div class="generate-field generate-field-wide">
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
                  :class="{
                    'is-disabled': paper.parseStatus !== 'COMPLETED',
                    'is-checked': selectedCompareIds.includes(paper.paperId),
                  }"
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
      </div>
    </section>

    <section class="list-card">
      <div class="list-toolbar">
        <div class="filter-tabs" role="tablist" aria-label="报告类型筛选">
          <button
            v-for="filter in TYPE_FILTERS"
            :key="filter.value"
            type="button"
            role="tab"
            class="filter-tab"
            :class="{ 'is-active': typeFilter === filter.value }"
            :aria-selected="typeFilter === filter.value"
            @click="selectTypeFilter(filter.value)"
          >
            {{ filter.label }}
            <span v-if="typeCounts[filter.value] !== null" class="tab-count">
              ({{ typeCounts[filter.value] }})
            </span>
          </button>
        </div>

        <div class="list-tools">
          <div class="search-wrap">
            <svg class="search-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
              <circle cx="7" cy="7" r="4.2" stroke="currentColor" stroke-width="1.4" />
              <path d="m10.2 10.2 3 3" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" />
            </svg>
            <input
              v-model="keyword"
              type="search"
              class="search-input"
              placeholder="搜索报告标题..."
              aria-label="搜索报告标题"
              @input="handleKeywordInput"
            />
          </div>

          <el-popover
            v-model:visible="filterPopoverVisible"
            trigger="click"
            placement="bottom-end"
            :width="248"
          >
            <template #reference>
              <button
                type="button"
                class="filter-trigger"
                :class="{ 'is-active': hasActiveFilter }"
              >
                <svg class="filter-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                  <path d="M2.5 3.5h11l-4.2 5v4.2l-2.6-1.2V8.5L2.5 3.5Z" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round" />
                </svg>
                筛选
                <span v-if="hasActiveFilter" class="filter-dot"></span>
              </button>
            </template>
            <div class="filter-panel">
              <label class="filter-label">所属项目</label>
              <el-select
                v-model="projectFilter"
                clearable
                filterable
                size="small"
                placeholder="全部项目"
                :loading="projectsLoading"
                class="filter-select"
                @change="handleProjectFilterChange"
              >
                <el-option
                  v-for="project in projects"
                  :key="project.id"
                  :label="project.name"
                  :value="project.id"
                />
              </el-select>
              <div class="filter-actions">
                <el-button link size="small" @click="resetFilters">重置筛选</el-button>
              </div>
            </div>
          </el-popover>
        </div>
      </div>

      <StateWrapper
        :loading="loading"
        :error="errorMessage"
        :empty="isEmpty"
        @retry="loadReports"
      >
        <template #loading>
          <div class="state-pad">
            <LoadingSkeleton :rows="5" />
          </div>
        </template>
        <template #error>
          <div class="state-pad">
            <ErrorState :message="errorMessage" @retry="loadReports" />
          </div>
        </template>
        <template #empty>
          <div class="state-pad">
            <EmptyState
              title="暂无分析报告"
              description="选择项目与文献后生成单篇分析或多文献比较报告，生成后的报告会出现在这里"
            />
          </div>
        </template>

        <el-table :data="reports" size="small" row-key="id" class="report-table">
          <el-table-column label="报告标题" min-width="320" show-overflow-tooltip>
            <template #default="{ row }">
              <button type="button" class="report-title" @click="openReport(row)">
                <span
                  class="report-icon"
                  :class="row.reportType === 'PAPER_COMPARE' ? 'is-compare' : 'is-single'"
                >
                  <svg
                    v-if="row.reportType === 'PAPER_COMPARE'"
                    viewBox="0 0 16 16"
                    fill="none"
                    aria-hidden="true"
                  >
                    <path d="M8 2.2 13.2 5 8 7.8 2.8 5 8 2.2Z" stroke="currentColor" stroke-width="1.2" stroke-linejoin="round" />
                    <path d="M2.8 8 8 10.8 13.2 8M2.8 10.8 8 13.6l5.2-2.8" stroke="currentColor" stroke-width="1.2" stroke-linecap="round" stroke-linejoin="round" />
                  </svg>
                  <svg v-else viewBox="0 0 16 16" fill="none" aria-hidden="true">
                    <path d="M3 12.5V8.5M8 12.5V4M13 12.5V6.5" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" />
                  </svg>
                </span>
                <span class="report-title-text">{{ row.title }}</span>
              </button>
            </template>
          </el-table-column>
          <el-table-column label="类型" width="130">
            <template #default="{ row }">
              <span
                class="type-badge"
                :class="row.reportType === 'PAPER_COMPARE' ? 'is-compare' : 'is-single'"
              >
                {{ REPORT_TYPE_LABELS[row.reportType as ReportType] }}
              </span>
            </template>
          </el-table-column>
          <el-table-column prop="version" label="版本" width="76">
            <template #default="{ row }">v{{ row.version }}</template>
          </el-table-column>
          <el-table-column label="模型" width="150" show-overflow-tooltip>
            <template #default="{ row }">{{ row.modelName || '-' }}</template>
          </el-table-column>
          <el-table-column label="更新时间" width="164">
            <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="132">
            <template #default="{ row }">
              <div class="row-actions">
                <button type="button" class="view-btn" @click="openReport(row)">
                  <svg viewBox="0 0 16 16" fill="none" aria-hidden="true">
                    <path
                      d="M1.8 8s2.3-4 6.2-4 6.2 4 6.2 4-2.3 4-6.2 4-6.2-4-6.2-4Z"
                      stroke="currentColor"
                      stroke-width="1.25"
                      stroke-linejoin="round"
                    />
                    <circle cx="8" cy="8" r="1.7" stroke="currentColor" stroke-width="1.25" />
                  </svg>
                  查看
                </button>
                <el-dropdown trigger="click" @command="(command: string) => handleMoreCommand(command, row)">
                  <button
                    type="button"
                    class="more-btn"
                    aria-label="更多操作"
                    :disabled="deletingId === row.id"
                  >
                    <svg viewBox="0 0 16 16" fill="currentColor" aria-hidden="true">
                      <circle cx="3.2" cy="8" r="1.2" />
                      <circle cx="8" cy="8" r="1.2" />
                      <circle cx="12.8" cy="8" r="1.2" />
                    </svg>
                  </button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item command="delete" :disabled="deletingId === row.id">
                        {{ deletingId === row.id ? '删除中…' : '删除' }}
                      </el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </StateWrapper>

      <div v-if="total > PAGE_SIZE" class="pagination">
        <el-pagination
          :current-page="pageNum"
          :page-size="PAGE_SIZE"
          :total="total"
          layout="prev, pager, next, total"
          @current-change="handlePageChange"
        />
      </div>
    </section>
  </section>
</template>

<style scoped>
.report-page {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.generate-card {
  padding: 18px 22px;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg, 12px);
  box-shadow: 0 2px 10px rgba(41, 53, 72, 0.04);
}

.generate-top {
  display: flex;
  align-items: flex-end;
  gap: 18px 22px;
  flex-wrap: wrap;
}

.generate-block {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.field-label {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-semibold, 600);
  color: var(--color-text-primary);
}

.label-accent {
  width: 3px;
  height: 14px;
  background-color: var(--color-primary);
  border-radius: 2px;
}

.type-pills {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.type-pill {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 34px;
  padding: 0 16px;
  font-family: inherit;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: 10px;
  transition:
    color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    box-shadow var(--duration-fast) var(--ease-standard);
}

.type-pill:hover {
  color: var(--color-primary);
  border-color: var(--color-primary-light-5);
}

.type-pill.is-active {
  color: #fff;
  background-color: var(--color-primary);
  border-color: var(--color-primary);
  box-shadow: 0 4px 10px rgba(113, 142, 175, 0.22);
}

.pill-icon {
  width: 15px;
  height: 15px;
  flex-shrink: 0;
}

.project-block {
  flex: 0 1 280px;
  min-width: 220px;
}

.project-select {
  width: 100%;
}

.project-select :deep(.el-select__wrapper) {
  min-height: 34px;
  border-radius: 10px;
}

.block-hint {
  margin-top: 4px;
}

.generate-submit {
  margin-left: auto;
}

.generate-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 34px;
  padding: 0 18px;
  font-family: inherit;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium, 500);
  color: #fff;
  cursor: pointer;
  background-color: var(--color-primary);
  border: 1px solid var(--color-primary);
  border-radius: 10px;
  box-shadow: 0 4px 10px rgba(113, 142, 175, 0.2);
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    opacity var(--duration-fast) var(--ease-standard);
  white-space: nowrap;
}

.generate-btn:hover:not(:disabled) {
  background-color: var(--color-primary-hover);
  border-color: var(--color-primary-hover);
}

.generate-btn:disabled {
  cursor: not-allowed;
  opacity: 0.5;
  box-shadow: none;
}

.generate-error-row {
  display: block;
  margin-top: 10px;
}

.generate-papers {
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px solid var(--color-border);
}

.generate-field {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.generate-field > label {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.generate-field-wide {
  width: 100%;
}

.generate-select {
  width: 100%;
  max-width: 560px;
}

.generate-hint {
  font-size: var(--font-size-2xs);
  line-height: 1.5;
  color: var(--color-text-tertiary);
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
  gap: 10px;
  width: 100%;
  padding: 12px 14px 14px;
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg, 12px);
}

.paper-checklist-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.paper-checklist-head > span:last-child {
  padding: 2px 9px;
  font-size: var(--font-size-2xs);
  font-weight: var(--font-weight-medium, 500);
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-radius: 999px;
}

.paper-checklist-state {
  padding: var(--space-3) 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  text-align: center;
}

.paper-check-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  max-height: 268px;
  padding-right: 2px;
  overflow-y: auto;
}

.paper-check-item {
  display: flex;
  align-items: center;
  gap: 9px;
  min-height: 52px;
  padding: 8px 11px;
  margin: 0;
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: 10px;
  transition:
    border-color var(--duration-fast, 150ms) var(--ease-standard, ease),
    background-color var(--duration-fast, 150ms) var(--ease-standard, ease),
    box-shadow var(--duration-fast, 150ms) var(--ease-standard, ease);
}

.paper-check-item :deep(.el-checkbox) {
  flex-shrink: 0;
  height: auto;
  margin-right: 0;
}

.paper-check-item:hover:not(.is-disabled) {
  background-color: var(--color-bg-surface);
  border-color: var(--color-border-strong);
}

.paper-check-item.is-checked {
  background-color: var(--color-primary-light-9);
  border-color: var(--color-primary-light-5);
  box-shadow: 0 0 0 2px rgba(113, 142, 175, 0.1);
}

.paper-check-item.is-disabled {
  cursor: not-allowed;
  background-color: var(--color-bg-surface);
  opacity: 0.58;
}

.paper-check-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  font-size: var(--font-size-xs);
  line-height: 1.45;
  color: var(--color-text-primary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.paper-check-meta {
  flex-shrink: 0;
  align-self: flex-start;
  padding-top: 1px;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
  white-space: nowrap;
}

.generate-error {
  font-size: var(--font-size-2xs);
  color: var(--color-danger);
}

.list-card {
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: 16px;
  box-shadow: 0 2px 10px rgba(31, 41, 55, 0.03);
}

.list-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  padding: 16px 20px 14px;
}

.filter-tabs {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.filter-tab {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 32px;
  padding: 0 14px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: 999px;
  transition:
    color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
  white-space: nowrap;
}

.filter-tab:hover {
  color: var(--color-primary);
  border-color: var(--color-primary-light-5);
}

.filter-tab.is-active {
  color: #fff;
  background-color: var(--color-primary);
  border-color: var(--color-primary);
}

.tab-count {
  font-size: var(--font-size-2xs);
  opacity: 0.78;
}

.list-tools {
  display: flex;
  align-items: center;
  gap: 10px;
}

.search-wrap {
  position: relative;
}

.search-icon {
  position: absolute;
  top: 50%;
  left: 12px;
  width: 14px;
  height: 14px;
  color: var(--color-text-tertiary);
  pointer-events: none;
  transform: translateY(-50%);
}

.search-input {
  width: 220px;
  height: 32px;
  padding: 0 12px 0 32px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-primary);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: 999px;
  outline: none;
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.search-input::placeholder {
  color: var(--color-text-tertiary);
}

.search-input:focus {
  background-color: var(--color-bg-surface);
  border-color: var(--color-primary-light-3);
}

.search-input::-webkit-search-cancel-button {
  cursor: pointer;
}

.filter-trigger {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 13px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: 999px;
  transition:
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.filter-trigger:hover {
  color: var(--color-primary);
  border-color: var(--color-primary-light-5);
}

.filter-trigger.is-active {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.filter-icon {
  width: 14px;
  height: 14px;
}

.filter-dot {
  width: 6px;
  height: 6px;
  background-color: var(--color-primary);
  border-radius: 50%;
}

.filter-panel {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.filter-label {
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.filter-select {
  width: 100%;
}

.filter-actions {
  display: flex;
  justify-content: flex-end;
}

.state-pad {
  padding: 8px 20px 20px;
}

.report-table {
  width: 100%;
  --el-table-border-color: var(--color-border);
  --el-table-row-hover-bg-color: var(--color-bg-hover);
  --el-table-header-bg-color: var(--color-bg-surface);
  --el-table-text-color: var(--color-text-primary);
  --el-table-header-text-color: var(--color-text-tertiary);
}

.report-table :deep(.el-table__inner-wrapper::before) {
  display: none;
}

.report-table :deep(th.el-table__cell) {
  padding: 9px 0;
  font-size: var(--font-size-2xs);
  font-weight: var(--font-weight-medium);
  background-color: var(--color-bg-surface);
  border-bottom-color: var(--color-border-subtle);
}

.report-table :deep(td.el-table__cell) {
  padding: 9px 0;
  font-size: var(--font-size-xs);
  border-bottom-color: var(--color-border-subtle);
}

.report-table :deep(.el-table__body tr:last-child td.el-table__cell) {
  border-bottom: none;
}

.report-table :deep(.el-table__body tr) {
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.report-title {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  max-width: 100%;
  padding: 0;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-primary);
  text-align: left;
  cursor: pointer;
  background: transparent;
  border: none;
}

.report-title:hover .report-title-text {
  color: var(--color-primary);
}

.report-title-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  transition: color var(--duration-fast) var(--ease-standard);
}

.report-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  width: 16px;
  height: 16px;
}

.report-icon svg {
  width: 15px;
  height: 15px;
}

.report-icon.is-single {
  color: var(--color-primary);
}

.report-icon.is-compare {
  color: var(--color-info);
}

.type-badge {
  display: inline-flex;
  align-items: center;
  padding: 2px 10px;
  font-size: var(--font-size-2xs);
  line-height: 1.6;
  border-radius: 999px;
  white-space: nowrap;
}

.type-badge.is-single {
  color: var(--color-secondary);
  background-color: var(--color-primary-soft);
}

.type-badge.is-compare {
  color: var(--color-info);
  background-color: var(--color-info-soft);
}

.row-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}

.view-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 26px;
  padding: 0 12px;
  font-family: inherit;
  font-size: var(--font-size-2xs);
  color: var(--color-secondary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-primary-light-5);
  border-radius: 999px;
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
  white-space: nowrap;
}

.view-btn svg {
  width: 13px;
  height: 13px;
}

.view-btn:hover {
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.more-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 26px;
  padding: 0;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: 999px;
  transition:
    color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.more-btn svg {
  width: 16px;
  height: 16px;
}

.more-btn:hover:not(:disabled) {
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
}

.more-btn:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.pagination {
  display: flex;
  justify-content: flex-end;
  padding: 12px 20px 16px;
  border-top: 1px solid var(--color-border-subtle);
}

@media (max-width: 860px) {
  .generate-submit {
    width: 100%;
    margin-left: 0;
  }

  .generate-btn {
    width: 100%;
  }

  .search-input {
    width: 160px;
  }
}

@media (max-width: 720px) {
  .generate-card {
    padding: 16px;
  }

  .paper-check-list {
    grid-template-columns: 1fr;
  }
}
</style>
