<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchProjects } from '@/api/project'
import { usePreferredProject } from '@/composables/usePreferredProject'
import {
  analyzeResearchGaps,
  approveResearchGap,
  archiveResearchGap,
  createResearchGap,
  deleteResearchGap,
  fetchProjectGaps,
  fetchResearchGapHistory,
  rejectResearchGap,
  updateResearchGap,
} from '@/api/insight'
import { isApiError } from '@/request/error'
import type { GapStatus, GapType, ResearchGap } from '@/types/insight'
import { GAP_ORIGIN_LABELS, GAP_STATUS_LABELS, GAP_TYPE_LABELS } from '@/types/insight'
import type { Project } from '@/types/project'
import type { CorrectionHistoryItem } from '@/types/correction'
import CorrectionHistoryDrawer from '@/components/correction/CorrectionHistoryDrawer.vue'
import NavIcon from '@/components/layout/NavIcon.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

const route = useRoute()
const router = useRouter()

const PROJECT_PAGE_SIZE = 100
type StatusFilterValue = GapStatus | 'ALL'
const STATUS_FILTERS: Array<{ value: StatusFilterValue; label: string }> = [
  { value: 'ALL', label: '全部' },
  { value: 'PENDING', label: '待确认' },
  { value: 'APPROVED', label: '已确认' },
  { value: 'REJECTED', label: '已驳回' },
  { value: 'ARCHIVED', label: '已归档' },
]

const projects = ref<Project[]>([])
const { selectedProjectId, remember, pickDefault } = usePreferredProject()
const gaps = ref<ResearchGap[]>([])
const loading = ref(true)
const analyzing = ref(false)
const errorMessage = ref('')
const statusFilter = ref<StatusFilterValue>('ALL')
const dialogVisible = ref(false)
const submitting = ref(false)
const editingId = ref<number | null>(null)

const form = reactive({
  title: '',
  gapType: 'RESEARCH_GAP' as GapType,
  description: '',
  rationale: '',
  feasibility: '',
  potentialValue: '',
  correctionNote: '',
})

const historyVisible = ref(false)
const historyLoading = ref(false)
const historyItems = ref<CorrectionHistoryItem[]>([])
const historyTitle = ref('科研空白纠错历史')

const routeProjectId = computed(() => Number(route.params.id ?? 0))
const isProjectContext = computed(() => routeProjectId.value > 0)
const projectId = computed(() => (isProjectContext.value ? routeProjectId.value : selectedProjectId.value))

const filteredGaps = computed(() =>
  statusFilter.value === 'ALL'
    ? gaps.value
    : gaps.value.filter((gap) => gap.status === statusFilter.value),
)

const summary = computed(() => {
  const total = gaps.value.length
  const pending = gaps.value.filter((gap) => gap.status === 'PENDING').length
  const approved = gaps.value.filter((gap) => gap.status === 'APPROVED').length
  const confidences = gaps.value
    .map((gap) => gap.confidence)
    .filter((value): value is number => typeof value === 'number')
  const average = confidences.length
    ? confidences.reduce((sum, value) => sum + value, 0) / confidences.length
    : 0
  return { total, pending, approved, average }
})

const isEmpty = computed(
  () => !loading.value && !errorMessage.value && gaps.value.length === 0,
)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadProjects(): Promise<void> {
  try {
    const result = await fetchProjects({ pageNum: 1, pageSize: PROJECT_PAGE_SIZE })
    projects.value = result.records
    if (!isProjectContext.value) {
      selectedProjectId.value = await pickDefault(result.records)
    }
  } catch {
    projects.value = []
  }
}

async function loadGaps(): Promise<void> {
  if (!projectId.value) {
    loading.value = false
    gaps.value = []
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    gaps.value = await fetchProjectGaps(projectId.value)
  } catch (error) {
    gaps.value = []
    errorMessage.value = resolveErrorMessage(error, '科研空白加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

async function handleAnalyze(): Promise<void> {
  if (!projectId.value || analyzing.value) {
    return
  }
  analyzing.value = true
  try {
    const created = await analyzeResearchGaps(projectId.value)
    if (created.length === 0) {
      ElMessage.info('本次未生成新的空白：可能与已有空白重复，或正式论文图谱、已审核知识与文献摘要中的可用证据不足')
    } else {
      ElMessage.success(`已生成 ${created.length} 条候选空白，请确认或驳回`)
      statusFilter.value = 'PENDING'
    }
    await loadGaps()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '空白分析失败，请稍后重试'))
  } finally {
    analyzing.value = false
  }
}

function openCreateDialog(): void {
  editingId.value = null
  Object.assign(form, {
    title: '',
    gapType: 'RESEARCH_GAP',
    description: '',
    rationale: '',
    feasibility: '',
    potentialValue: '',
    correctionNote: '',
  })
  dialogVisible.value = true
}

function openEditDialog(gap: ResearchGap): void {
  editingId.value = gap.id
  Object.assign(form, {
    title: gap.title,
    gapType: gap.gapType,
    description: gap.description,
    rationale: gap.rationale ?? '',
    feasibility: gap.feasibility ?? '',
    potentialValue: gap.potentialValue ?? '',
    correctionNote: '',
  })
  dialogVisible.value = true
}

async function openHistory(gap: ResearchGap): Promise<void> {
  historyTitle.value = `纠错历史 · ${gap.title}`
  historyVisible.value = true
  historyLoading.value = true
  historyItems.value = []
  try {
    historyItems.value = await fetchResearchGapHistory(gap.id)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '纠错历史加载失败'))
  } finally {
    historyLoading.value = false
  }
}

async function submitForm(): Promise<void> {
  if (!projectId.value || submitting.value) {
    return
  }
  if (!form.title.trim() || !form.description.trim()) {
    ElMessage.warning('请填写标题与描述')
    return
  }
  submitting.value = true
  try {
    if (editingId.value) {
      await updateResearchGap(editingId.value, {
        title: form.title.trim(),
        description: form.description.trim(),
        gapType: form.gapType,
        rationale: form.rationale || null,
        feasibility: form.feasibility || null,
        potentialValue: form.potentialValue || null,
        correctionNote: form.correctionNote.trim() || null,
      })
      ElMessage.success('已更新科研空白，纠错历史已记录')
    } else {
      await createResearchGap(projectId.value, {
        title: form.title.trim(),
        description: form.description.trim(),
        gapType: form.gapType,
        rationale: form.rationale || undefined,
        feasibility: form.feasibility || undefined,
        potentialValue: form.potentialValue || undefined,
      })
      ElMessage.success('已记录科研空白')
    }
    dialogVisible.value = false
    await loadGaps()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '保存失败'))
  } finally {
    submitting.value = false
  }
}

async function approveGap(gap: ResearchGap): Promise<void> {
  try {
    await approveResearchGap(gap.id)
    ElMessage.success('已确认该科研空白')
    await loadGaps()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '确认失败'))
  }
}

async function rejectGap(gap: ResearchGap): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt('请填写驳回原因', '驳回科研空白', {
      confirmButtonText: '驳回',
      cancelButtonText: '取消',
      inputPlaceholder: '例如：证据不足，暂不成立',
      inputValidator: (text) => (text && text.trim().length > 0 ? true : '驳回原因不能为空'),
    })
    await rejectResearchGap(gap.id, value.trim())
    ElMessage.success('已驳回')
    await loadGaps()
  } catch (error) {
    if (error instanceof Error && error.message) {
      ElMessage.error(resolveErrorMessage(error, '驳回失败'))
    }
  }
}

async function archiveGap(gap: ResearchGap): Promise<void> {
  try {
    await archiveResearchGap(gap.id)
    ElMessage.success('已归档')
    await loadGaps()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '归档失败'))
  }
}

async function removeGap(gap: ResearchGap): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除「${gap.title}」吗？删除后不可恢复。`, '删除科研空白', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
    await deleteResearchGap(gap.id)
    ElMessage.success('已删除')
    await loadGaps()
  } catch (error) {
    if (error instanceof Error && error.message) {
      ElMessage.error(resolveErrorMessage(error, '删除失败'))
    }
  }
}

function openEvidence(paperId: number, pageNumber: number | null): void {
  void router.push({
    name: 'literature-read',
    params: { paperId },
    query: pageNumber ? { page: String(pageNumber) } : {},
  })
}

function confidenceText(value: number | null): string {
  return typeof value === 'number' ? `${Math.round(value * 100)}%` : '—'
}

function originLabel(origin: string | null): string {
  return origin === 'AUTHOR_EXPLICIT'
    ? GAP_ORIGIN_LABELS.AUTHOR_EXPLICIT
    : GAP_ORIGIN_LABELS.AI_INFERENCE
}

watch(projectId, () => {
  if (!isProjectContext.value) {
    remember(selectedProjectId.value)
  }
  void loadGaps()
})

onMounted(async () => {
  await loadProjects()
  await loadGaps()
})
</script>

<template>
  <section class="gap-page">
    <header class="page-header">
      <div class="header-text">
        <p class="eyebrow">Frontier Analysis</p>
        <h2 class="page-title">科研空白</h2>
        <p class="page-desc">
          以项目正式论文图谱（背景问题、方法、实验与结果、不足与局限）、已保存研究关系、已审核知识与文献摘要为证据，识别候选科研空白、潜在切入点与验证思路；区分作者明确提出与 AI 综合推断，单篇论文仅分析当前论文范围，AI 结果默认待确认。
        </p>
      </div>
      <div class="header-actions">
        <el-select
          v-if="!isProjectContext"
          v-model="selectedProjectId"
          class="project-select"
          placeholder="选择项目"
          filterable
        >
          <el-option v-for="project in projects" :key="project.id" :value="project.id" :label="project.name" />
        </el-select>
        <el-select v-model="statusFilter" class="status-select" aria-label="按状态筛选">
          <el-option
            v-for="filter in STATUS_FILTERS"
            :key="filter.value"
            :value="filter.value"
            :label="filter.label"
          />
        </el-select>
        <el-button @click="openCreateDialog">手工记录</el-button>
        <el-button type="primary" :loading="analyzing" @click="handleAnalyze">
          <NavIcon v-if="!analyzing" name="spark" :size="15" />
          <span class="button-text">分析科研空白</span>
        </el-button>
      </div>
    </header>

    <div class="summary-strip">
      <div class="summary-item">
        <span class="summary-value">{{ summary.total }}</span>
        <span class="summary-label">全部洞察</span>
      </div>
      <div class="summary-item">
        <span class="summary-value">{{ summary.pending }}</span>
        <span class="summary-label">待确认</span>
      </div>
      <div class="summary-item">
        <span class="summary-value">{{ summary.approved }}</span>
        <span class="summary-label">已确认</span>
      </div>
      <div class="summary-item">
        <span class="summary-value">{{ confidenceText(summary.average || null) }}</span>
        <span class="summary-label">平均置信度</span>
      </div>
      <div class="summary-note">
        分析使用项目内正式文献集合的四大板块正式图谱、原文证据页码、已保存有效研究关系与文献摘要；单篇论文仅输出当前论文范围内的局限与未来方向；文献覆盖不足或证据不足会明确提示。
      </div>
    </div>

    <div class="filter-bar">
      <span class="filter-count">{{ filteredGaps.length }} 条</span>
    </div>

    <div v-if="!isProjectContext && projects.length === 0" class="state-card">
      <EmptyState title="暂无项目" description="创建项目并上传文献后，即可分析科研空白" />
    </div>
    <div v-else-if="loading" class="state-card">
      <LoadingSkeleton :rows="5" />
    </div>
    <div v-else-if="errorMessage" class="state-card">
      <ErrorState :message="errorMessage" @retry="loadGaps" />
    </div>
    <div v-else-if="isEmpty" class="state-card">
      <EmptyState
        title="暂无科研空白"
        description="先审核通过单篇论文图谱、或上传解析文献并审核知识，再点击「分析科研空白」"
      />
    </div>
    <div v-else class="gap-grid">
      <article
        v-for="gap in filteredGaps"
        :key="gap.id"
        class="gap-card"
        :class="{ 'is-pending': gap.status === 'PENDING' }"
      >
        <div class="card-top">
          <span class="type-badge">{{ GAP_TYPE_LABELS[gap.gapType] }}</span>
          <span
            v-if="gap.origin"
            class="origin-badge"
            :class="gap.origin === 'AUTHOR_EXPLICIT' ? 'is-author' : 'is-ai'"
            :title="gap.origin === 'AUTHOR_EXPLICIT'
              ? '候选空白直接来自论文作者明确指出的局限或未来研究方向'
              : '由 AI 综合多篇文献的方法、实验、结果与研究关系归纳，并非作者原话'"
          >
            {{ originLabel(gap.origin) }}
          </span>
          <span class="status-badge" :class="`is-${gap.status.toLowerCase()}`">
            {{ GAP_STATUS_LABELS[gap.status] }}
          </span>
          <span class="confidence">置信度 {{ confidenceText(gap.confidence) }}</span>
          <el-tag v-if="gap.corrected" size="small" type="success">已纠错</el-tag>
        </div>
        <h3 class="card-title">{{ gap.title }}</h3>
        <p class="card-desc">{{ gap.description }}</p>

        <div v-if="gap.rationale" class="card-block">
          <p class="block-label">判断依据</p>
          <p class="block-text">{{ gap.rationale }}</p>
        </div>
        <div class="card-columns">
          <div v-if="gap.feasibility" class="card-block">
            <p class="block-label">潜在切入点 / 验证思路</p>
            <p class="block-text">{{ gap.feasibility }}</p>
          </div>
          <div v-if="gap.potentialValue" class="card-block">
            <p class="block-label">潜在价值</p>
            <p class="block-text">{{ gap.potentialValue }}</p>
          </div>
        </div>

        <div v-if="gap.evidenceNote" class="card-block evidence-note">
          <p class="block-label">证据与覆盖提示</p>
          <p class="block-text">{{ gap.evidenceNote }}</p>
        </div>

        <div v-if="gap.evidence.length" class="evidence-list">
          <p class="block-label">证据来源</p>
          <button
            v-for="(evidence, index) in gap.evidence"
            :key="index"
            type="button"
            class="evidence-item"
            @click="openEvidence(evidence.paperId, evidence.pageNumber)"
          >
            <span class="evidence-page">文献 #{{ evidence.paperId }} · P{{ evidence.pageNumber ?? '—' }}</span>
            <span class="evidence-text">{{ evidence.evidenceText || '查看原文' }}</span>
          </button>
        </div>
        <p v-else class="evidence-empty">暂无原文证据，结论为归纳性判断</p>

        <div class="card-footer">
          <span class="card-model">{{ gap.modelName || '人工记录' }}</span>
          <div class="card-actions">
            <template v-if="gap.status === 'PENDING'">
              <el-button size="small" @click="openEditDialog(gap)">纠错</el-button>
              <el-button size="small" @click="rejectGap(gap)">驳回</el-button>
              <el-button size="small" type="primary" @click="approveGap(gap)">确认</el-button>
            </template>
            <template v-else>
              <el-button size="small" @click="openEditDialog(gap)">编辑</el-button>
              <el-button v-if="gap.status === 'APPROVED'" size="small" @click="archiveGap(gap)">归档</el-button>
              <el-button size="small" type="danger" plain @click="removeGap(gap)">删除</el-button>
            </template>
            <el-button size="small" text @click="openHistory(gap)">历史</el-button>
          </div>
        </div>
      </article>
    </div>

    <el-dialog
      v-model="dialogVisible"
      :title="editingId ? '编辑科研空白' : '记录科研空白'"
      width="560px"
    >
      <el-form label-position="top">
        <el-form-item label="标题" required>
          <el-input v-model="form.title" maxlength="255" placeholder="用一句话描述空白或研究方向" />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="form.gapType" class="full-width">
            <el-option
              v-for="(label, key) in GAP_TYPE_LABELS"
              :key="key"
              :value="key"
              :label="label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="描述" required>
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="3"
            maxlength="20000"
            placeholder="具体说明这个空白是什么、为什么重要"
          />
        </el-form-item>
        <el-form-item label="判断依据">
          <el-input v-model="form.rationale" type="textarea" :rows="2" placeholder="基于哪些已审核知识或文献" />
        </el-form-item>
        <el-form-item label="可行性">
          <el-input v-model="form.feasibility" type="textarea" :rows="2" placeholder="潜在研究切入点、验证思路、需要补充的数据或实验条件" />
        </el-form-item>
        <el-form-item label="潜在价值">
          <el-input v-model="form.potentialValue" type="textarea" :rows="2" placeholder="理论或应用价值" />
        </el-form-item>
        <el-form-item v-if="editingId" label="纠错说明">
          <el-input
            v-model="form.correctionNote"
            maxlength="500"
            placeholder="说明本次修正了什么，例如：AI 归纳的可行性依据不足"
          />
          <p class="form-hint">编辑将标记为「已纠错」，修改前后的字段会写入纠错历史。</p>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>

    <CorrectionHistoryDrawer
      v-model:visible="historyVisible"
      :title="historyTitle"
      :loading="historyLoading"
      :items="historyItems"
    />
  </section>
</template>

<style scoped>
.gap-page {
  padding-bottom: var(--space-8);
}

.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  margin-bottom: var(--space-5);
}

.header-text {
  flex: 1;
  min-width: 0;
}

.eyebrow {
  margin: 0 0 var(--space-1);
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.page-title {
  margin: 0 0 var(--space-1);
  font-family: var(--font-family-display);
  font-size: var(--font-size-2xl);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.page-desc {
  max-width: 680px;
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.header-actions {
  display: flex;
  flex-wrap: nowrap;
  flex-shrink: 0;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-2);
}

.project-select {
  width: 190px;
}

.status-select {
  width: 130px;
}

.button-text {
  margin-left: var(--space-1);
}

.summary-strip {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-7);
  padding: var(--space-4) var(--space-5);
  margin-bottom: var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.summary-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.summary-value {
  font-family: var(--font-family-display);
  font-size: var(--font-size-xl);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.summary-label {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  letter-spacing: 0.04em;
}

.summary-note {
  margin-left: auto;
  max-width: 360px;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.filter-bar {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
}

.filter-count {
  margin-left: auto;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.state-card {
  padding: var(--space-6);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.gap-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(380px, 1fr));
  gap: var(--space-4);
}

.gap-card {
  display: flex;
  flex-direction: column;
  padding: var(--space-5);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  transition: border-color var(--duration-base) var(--ease-standard);
}

.gap-card:hover {
  border-color: var(--color-border-strong);
}

.gap-card.is-pending {
  border-style: dashed;
}

.card-top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.type-badge,
.status-badge {
  padding: 1px var(--space-2);
  font-size: var(--font-size-xs);
  border-radius: var(--radius-pill);
  border: 1px solid var(--color-border);
  color: var(--color-text-secondary);
}

.origin-badge {
  padding: 1px var(--space-2);
  font-size: var(--font-size-xs);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
  color: var(--color-text-secondary);
}

.origin-badge.is-author {
  color: var(--color-success);
  background-color: var(--color-success-soft);
  border-color: #bcd9c9;
}

.origin-badge.is-ai {
  color: var(--color-ai-text);
  background-color: var(--color-ai-soft);
  border-color: var(--color-ai-border);
}

.evidence-note {
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.status-badge.is-pending {
  border-style: dashed;
}

.status-badge.is-approved {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.status-badge.is-rejected {
  color: var(--color-danger);
  border-color: var(--color-danger);
}

.status-badge.is-archived {
  color: var(--color-text-tertiary);
}

.confidence {
  margin-left: auto;
  font-family: var(--font-family-mono);
  font-size: 11px;
  color: var(--color-text-tertiary);
}

.card-title {
  margin: 0 0 var(--space-2);
  font-family: var(--font-family-display);
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-tight);
  color: var(--color-text-primary);
}

.card-desc {
  margin: 0 0 var(--space-4);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.card-block {
  margin-bottom: var(--space-3);
}

.card-columns {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-3);
}

.block-label {
  margin: 0 0 2px;
  font-size: 11px;
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.block-text {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.evidence-list {
  margin-top: var(--space-3);
}

.evidence-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  width: 100%;
  padding: var(--space-2);
  margin-top: var(--space-1);
  text-align: left;
  background-color: var(--color-bg-subtle);
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.evidence-item:hover {
  border-color: var(--color-border-strong);
}

.evidence-page {
  font-family: var(--font-family-mono);
  font-size: 10px;
  color: var(--color-text-tertiary);
}

.evidence-text {
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.evidence-empty {
  margin: var(--space-3) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.card-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  margin-top: auto;
  padding-top: var(--space-4);
}

.card-model {
  font-family: var(--font-family-mono);
  font-size: 10px;
  color: var(--color-text-tertiary);
}

.card-actions {
  display: flex;
  gap: var(--space-2);
}

.full-width {
  width: 100%;
}

@media (max-width: 1080px) {
  .page-header {
    flex-direction: column;
  }

  .header-actions {
    flex-wrap: wrap;
    justify-content: flex-start;
  }

  .summary-strip {
    gap: var(--space-4);
  }

  .summary-note {
    margin-left: 0;
    max-width: none;
  }

  .gap-grid {
    grid-template-columns: 1fr;
  }

  .card-columns {
    grid-template-columns: 1fr;
  }
}
.form-hint {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
