<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  deleteReport,
  downloadReport,
  fetchReport,
  fetchReportVersions,
  restoreReportVersion,
  updateReport,
} from '@/api/report'
import { isApiError } from '@/request/error'
import type { AnalysisReport, ReportExportFormat, ReportVersion } from '@/types/report'
import { REPORT_EXPORT_OPTIONS, REPORT_TYPE_LABELS } from '@/types/report'
import { formatDateTime } from '@/utils/format'
import ReportContentView from '@/components/report/ReportContentView.vue'
import CompareReportView from '@/components/report/CompareReportView.vue'
import SingleReportView from '@/components/report/SingleReportView.vue'
import { normalizeCompareReportContent } from '@/components/report/compareReportFormat'
import { normalizeSingleReportContent } from '@/components/report/singleReportFormat'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StateWrapper from '@/components/common/StateWrapper.vue'

const route = useRoute()
const router = useRouter()

const reportId = computed(() => Number(route.params.id ?? 0))
const loading = ref(true)
const errorMessage = ref('')
const report = ref<AnalysisReport | null>(null)
const remark = ref('')
const savingRemark = ref(false)
const exporting = ref(false)

const editMode = ref(false)
const editTitle = ref('')
const editContent = ref<Record<string, unknown>>({})
const editChangeNote = ref('')
const emptyContentText = ref('')
const savingEdit = ref(false)

const versionVisible = ref(false)
const versions = ref<ReportVersion[]>([])
const versionsLoading = ref(false)
const restoringId = ref<number | null>(null)

const displayContent = computed<Record<string, unknown>>(() => {
  const content = report.value?.content ?? {}
  if (!report.value || Object.keys(content).length === 0) {
    return content
  }
  return report.value.reportType === 'PAPER_COMPARE'
    ? normalizeCompareReportContent(content)
    : content
})

/** 单篇文献分析报告的易读渲染内容：结合知识图谱与阅读批注解释四个方面 */
const singleReportContent = computed(() => normalizeSingleReportContent(report.value?.content))

/** 编辑时以当前展示的可读结构为草稿，旧的图谱数据报告保存后转为可读结构 */
function editableSource(): Record<string, unknown> {
  const source = report.value?.content ?? {}
  if (report.value?.reportType === 'PAPER_COMPARE') {
    return normalizeCompareReportContent(source)
  }
  if (report.value?.reportType === 'PAPER_ANALYSIS') {
    return normalizeSingleReportContent(source) as unknown as Record<string, unknown>
  }
  return source
}

const sourceLabel = '文献'

const sourceLink = (id: number): string => `/literature/${id}`

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadReport(): Promise<void> {
  if (!reportId.value) {
    loading.value = false
    errorMessage.value = '报告 ID 无效'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchReport(reportId.value)
    report.value = result
    remark.value = result.remark ?? ''
  } catch (error) {
    report.value = null
    errorMessage.value = messageOf(error, '报告加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

async function saveRemark(): Promise<void> {
  if (!report.value || savingRemark.value) {
    return
  }
  savingRemark.value = true
  try {
    report.value = await updateReport(report.value.id, { remark: remark.value })
    ElMessage.success('批注已保存')
  } catch (error) {
    ElMessage.error(messageOf(error, '批注保存失败'))
  } finally {
    savingRemark.value = false
  }
}

/** 进入正文内联编辑：基于当前内容深拷贝一份草稿，取消时可直接丢弃 */
function openEdit(): void {
  if (!report.value) {
    return
  }
  editTitle.value = report.value.title
  editContent.value = JSON.parse(JSON.stringify(editableSource())) as Record<string, unknown>
  editChangeNote.value = ''
  emptyContentText.value =
    Object.keys(editContent.value).length === 0
      ? JSON.stringify(editContent.value, null, 2)
      : ''
  editMode.value = true
}

function cancelEdit(): void {
  if (savingEdit.value) {
    return
  }
  editMode.value = false
  editChangeNote.value = ''
  emptyContentText.value = ''
}

/** 按 JSON 路径回写原正文中的字段，保持嵌套结构与字段位置不变 */
function setByPath(target: Record<string, unknown>, path: Array<string | number>, value: unknown): void {
  if (path.length === 0) {
    return
  }
  let cursor: unknown = target
  for (let i = 0; i < path.length - 1; i += 1) {
    if (cursor === null || typeof cursor !== 'object') {
      return
    }
    cursor = (cursor as Record<string | number, unknown>)[path[i]]
  }
  if (cursor === null || typeof cursor !== 'object') {
    return
  }
  ;(cursor as Record<string | number, unknown>)[path[path.length - 1]] = value
}

function handleFieldUpdate(path: Array<string | number>, value: unknown): void {
  setByPath(editContent.value, path, value)
}

async function submitEdit(): Promise<void> {
  if (!report.value || savingEdit.value) {
    return
  }
  let content = editContent.value
  if (Object.keys(content).length === 0 && emptyContentText.value.trim()) {
    try {
      const parsed: unknown = JSON.parse(emptyContentText.value)
      if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) {
        ElMessage.warning('报告正文必须是 JSON 对象')
        return
      }
      content = parsed as Record<string, unknown>
    } catch {
      ElMessage.warning('报告正文不是合法 JSON，请检查后再保存')
      return
    }
  }
  savingEdit.value = true
  try {
    report.value = await updateReport(report.value.id, {
      title: editTitle.value.trim() || undefined,
      content,
      changeNote: editChangeNote.value.trim() || undefined,
    })
    editMode.value = false
    editChangeNote.value = ''
    emptyContentText.value = ''
    ElMessage.success('报告已保存，历史版本已记录')
  } catch (error) {
    ElMessage.error(messageOf(error, '报告保存失败'))
  } finally {
    savingEdit.value = false
  }
}

async function openVersions(): Promise<void> {
  if (!report.value) {
    return
  }
  versionVisible.value = true
  versionsLoading.value = true
  try {
    versions.value = await fetchReportVersions(report.value.id)
  } catch (error) {
    versions.value = []
    ElMessage.error(messageOf(error, '历史版本加载失败'))
  } finally {
    versionsLoading.value = false
  }
}

async function handleRestore(version: ReportVersion): Promise<void> {
  if (!report.value) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `恢复后将基于 v${version.version} 生成新版本，当前内容仍保留在历史中，确认恢复？`,
      '恢复历史版本',
      { type: 'warning', confirmButtonText: '恢复', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  restoringId.value = version.id
  try {
    report.value = await restoreReportVersion(report.value.id, version.id)
    remark.value = report.value.remark ?? ''
    ElMessage.success(`已恢复到 v${version.version}`)
    versions.value = await fetchReportVersions(report.value.id)
  } catch (error) {
    ElMessage.error(messageOf(error, '恢复失败'))
  } finally {
    restoringId.value = null
  }
}

/** 触发浏览器下载 */
function saveAs(buffer: ArrayBuffer, fileName: string): void {
  const blob = new Blob([buffer])
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = fileName
  document.body.appendChild(anchor)
  anchor.click()
  document.body.removeChild(anchor)
  URL.revokeObjectURL(url)
}

async function handleExport(format: ReportExportFormat): Promise<void> {
  if (!report.value || exporting.value) {
    return
  }
  exporting.value = true
  try {
    const current = report.value
    const buffer = await downloadReport(current.id, format)
    if (!buffer || buffer.byteLength === 0) {
      ElMessage.warning('未获取到导出文件，请确认后端已启用真实接口')
      return
    }
    const option = REPORT_EXPORT_OPTIONS.find((item) => item.value === format)
    const fileName = `report-${current.id}-v${current.version}.${option?.extension ?? format}`
    saveAs(buffer, fileName)
    ElMessage.success(`已开始下载 ${fileName}`)
  } catch (error) {
    ElMessage.error(messageOf(error, '导出失败，请稍后重试'))
  } finally {
    exporting.value = false
  }
}

/** el-dropdown 的 command 是字符串联合，这里收敛为导出格式 */
function handleExportCommand(command: string | number | object): void {
  void handleExport(String(command) as ReportExportFormat)
}

async function handleDelete(): Promise<void> {
  if (!report.value) {
    return
  }
  try {
    await ElMessageBox.confirm(`删除报告「${report.value.title}」后不可恢复，确认删除？`, '删除报告', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await deleteReport(report.value.id)
    ElMessage.success('报告已删除')
    void router.push({ name: 'reports' })
  } catch (error) {
    ElMessage.error(messageOf(error, '删除失败'))
  }
}

onMounted(loadReport)
</script>

<template>
  <section class="report-detail">
    <header class="page-header">
      <div class="header-main">
        <el-input
          v-if="editMode"
          v-model="editTitle"
          class="title-editor"
          maxlength="255"
          placeholder="报告标题"
        />
        <h2 v-else class="page-title">{{ report?.title || '分析报告' }}</h2>
        <p v-if="report" class="page-desc">
          {{ REPORT_TYPE_LABELS[report.reportType] }} · v{{ report.version }} ·
          {{ formatDateTime(report.updatedAt) }}
        </p>
      </div>
      <div v-if="report && editMode" class="header-actions">
        <el-button size="small" :disabled="savingEdit" @click="cancelEdit">
          <svg class="action-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path d="m4.5 4.5 7 7m0-7-7 7" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" />
          </svg>
          取消编辑
        </el-button>
        <el-button size="small" type="primary" :loading="savingEdit" @click="submitEdit">
          <svg v-if="!savingEdit" class="action-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path d="m3.5 8.2 3 3 6-6.4" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
          保存修改
        </el-button>
      </div>
      <div v-else-if="report" class="header-actions">
        <el-button size="small" @click="openEdit">
          <svg class="action-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path d="M10.9 2.9 13.1 5.1 5.5 12.7l-2.8.4.4-2.8 7.8-7.4Z" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round" />
          </svg>
          编辑正文
        </el-button>
        <el-button size="small" @click="openVersions">
          <svg class="action-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <circle cx="8" cy="8" r="5.3" stroke="currentColor" stroke-width="1.3" />
            <path d="M8 5.2V8l2 1.2" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
          历史版本
        </el-button>
        <el-dropdown
          trigger="click"
          :disabled="exporting"
          @command="handleExportCommand"
        >
          <el-button size="small" :loading="exporting">
            <svg v-if="!exporting" class="action-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
              <path d="M8 2.8v7.2m0 0 2.5-2.5M8 10 5.5 7.5M3.2 12.6h9.6" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
            导出
            <svg class="action-caret" viewBox="0 0 16 16" fill="none" aria-hidden="true">
              <path d="m4.8 6.6 3.2 3.2 3.2-3.2" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item
                v-for="option in REPORT_EXPORT_OPTIONS"
                :key="option.value"
                :command="option.value"
              >
                {{ option.label }}
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <span class="action-divider" aria-hidden="true"></span>
        <el-button size="small" type="danger" plain @click="handleDelete">
          <svg class="action-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path d="M3.5 4.5h9M6.2 4.5V3.2h3.6v1.3M5 4.5l.5 8.3h5L11 4.5M6.8 7v3.4M9.2 7v3.4" stroke="currentColor" stroke-width="1.25" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
          删除
        </el-button>
      </div>
    </header>

    <StateWrapper :loading="loading" :error="errorMessage" :empty="false" @retry="loadReport">
      <template #loading>
        <LoadingSkeleton :rows="6" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadReport" />
      </template>

      <div v-if="report" class="detail-grid">
        <el-card shadow="never" class="detail-card">
          <template #header>
            <div class="card-header">
              <span>报告内容</span>
              <el-tag size="small" type="info">{{ report.modelName || 'AI 生成' }}</el-tag>
            </div>
          </template>
          <el-descriptions :column="2" border size="small" class="meta-desc">
            <el-descriptions-item label="报告类型">
              {{ REPORT_TYPE_LABELS[report.reportType] }}
            </el-descriptions-item>
            <el-descriptions-item label="当前版本">v{{ report.version }}</el-descriptions-item>
            <el-descriptions-item label="生成时间">
              {{ formatDateTime(report.createdAt) }}
            </el-descriptions-item>
            <el-descriptions-item label="更新时间">
              {{ formatDateTime(report.updatedAt) }}
            </el-descriptions-item>
            <el-descriptions-item :label="`关联${sourceLabel}`" :span="2">
              <template v-if="report.sourceIds.length">
                <el-link
                  v-for="id in report.sourceIds"
                  :key="id"
                  type="primary"
                  :underline="false"
                  class="source-link"
                  @click="router.push(sourceLink(id))"
                >
                  {{ sourceLabel }} #{{ id }}
                </el-link>
              </template>
              <span v-else class="muted">未关联</span>
            </el-descriptions-item>
          </el-descriptions>

          <div v-if="editMode" class="inline-edit-toolbar">
            <span class="inline-edit-hint">正在原文位置直接编辑，保存后将记录为新版本</span>
            <el-input
              v-model="editChangeNote"
              size="small"
              maxlength="500"
              placeholder="修改说明（写入版本记录，可选）"
              class="inline-edit-note"
            />
          </div>

          <template v-if="editMode">
            <ReportContentView
              v-if="Object.keys(editContent).length > 0"
              :content="editContent"
              editable
              @update-field="handleFieldUpdate"
            />
            <div v-else class="empty-inline-editor">
              <p class="empty-inline-hint">报告内容为空，可填写正文 JSON 对象：</p>
              <el-input
                v-model="emptyContentText"
                type="textarea"
                :rows="10"
                class="content-json-editor"
              />
            </div>
          </template>
          <template v-else>
            <EmptyState
              v-if="Object.keys(displayContent).length === 0"
              title="暂无报告内容"
              description="报告内容为空，可点击「编辑正文」补充"
            />
            <SingleReportView
              v-else-if="report.reportType === 'PAPER_ANALYSIS'"
              :content="singleReportContent"
            />
            <CompareReportView v-else :content="displayContent" />
          </template>
        </el-card>

        <el-card shadow="never" class="detail-card remark-card">
          <template #header>我的批注</template>
          <el-input
            v-model="remark"
            type="textarea"
            :rows="10"
            maxlength="2000"
            show-word-limit
            placeholder="记录阅读结论、待验证点或与知识图谱的关联"
          />
          <el-button
            type="primary"
            size="small"
            class="remark-save"
            :loading="savingRemark"
            @click="saveRemark"
          >
            保存批注
          </el-button>
        </el-card>
      </div>
    </StateWrapper>

    <el-drawer v-model="versionVisible" title="历史版本" size="420px">
      <LoadingSkeleton v-if="versionsLoading" :rows="4" />
      <EmptyState v-else-if="versions.length === 0" title="暂无历史版本" />
      <ul v-else class="version-list">
        <li v-for="version in versions" :key="version.id" class="version-item">
          <div class="version-head">
            <span class="version-name">v{{ version.version }}</span>
            <span class="version-time">{{ formatDateTime(version.createdAt) }}</span>
          </div>
          <p class="version-note">{{ version.changeNote || '无修改说明' }}</p>
          <el-button
            v-if="report && version.version !== report.version"
            size="small"
            :loading="restoringId === version.id"
            @click="handleRestore(version)"
          >
            恢复此版本
          </el-button>
          <el-tag v-else size="small" type="success">当前版本</el-tag>
        </li>
      </ul>
    </el-drawer>
  </section>
</template>

<style scoped>
.report-detail {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
}

.header-main {
  flex: 1 1 auto;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.page-title {
  margin: 0;
  font-size: var(--font-size-xl);
  font-weight: var(--font-weight-bold);
  line-height: 1.45;
  color: var(--color-text-primary);
  word-break: break-word;
}

.page-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.title-editor {
  width: min(560px, 70vw);
  max-width: 100%;
}

.title-editor :deep(.el-input__wrapper) {
  padding: 2px 10px;
  border-radius: var(--radius-md, 8px);
}

.title-editor :deep(.el-input__inner) {
  font-size: var(--font-size-xl);
  font-weight: var(--font-weight-semibold, 600);
  color: var(--color-text-primary);
}

.inline-edit-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-3);
  margin-bottom: var(--space-3);
  padding: 8px 10px;
  background-color: var(--color-primary-soft);
  border: 1px solid var(--color-primary-light-5);
  border-radius: var(--radius-md, 8px);
}

.inline-edit-hint {
  font-size: var(--font-size-xs);
  color: var(--color-secondary);
  white-space: nowrap;
}

.inline-edit-note {
  flex: 1;
  min-width: 220px;
}

.empty-inline-editor {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.empty-inline-hint {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.content-json-editor :deep(textarea) {
  font-family: var(--font-family-mono, monospace);
  font-size: 12px;
}

.header-actions {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 2px;
  margin-top: -2px;
}

.header-actions :deep(.el-button) {
  height: 30px;
  margin-left: 0;
  padding: 0 10px;
  font-family: inherit;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
  background-color: transparent;
  border: 1px solid transparent;
  border-radius: 8px;
  box-shadow: none;
  transition:
    color 0.16s ease,
    background-color 0.16s ease,
    border-color 0.16s ease;
}

.header-actions :deep(.el-button:hover),
.header-actions :deep(.el-button:focus-visible) {
  color: var(--color-secondary);
  background-color: rgba(113, 142, 175, 0.09);
  border-color: rgba(113, 142, 175, 0.16);
}

.header-actions :deep(.el-button:active) {
  background-color: var(--color-primary-soft);
}

.header-actions :deep(.el-button--primary) {
  color: #fff;
  background-color: var(--color-primary);
  border-color: var(--color-primary);
  box-shadow: 0 2px 6px rgba(113, 142, 175, 0.22);
}

.header-actions :deep(.el-button--primary:hover),
.header-actions :deep(.el-button--primary:focus-visible) {
  color: #fff;
  background-color: var(--color-primary-hover);
  border-color: var(--color-primary-hover);
}

.header-actions :deep(.el-button--danger) {
  color: var(--color-danger);
  background-color: transparent;
  border-color: transparent;
}

.header-actions :deep(.el-button--danger:hover),
.header-actions :deep(.el-button--danger:focus-visible) {
  color: #a5665e;
  background-color: var(--color-danger-soft);
  border-color: var(--color-danger-light-5);
}

.header-actions :deep(.el-dropdown) {
  display: inline-flex;
}

.header-actions :deep(.action-icon) {
  width: 14px;
  height: 14px;
  margin-right: 5px;
  flex-shrink: 0;
  vertical-align: -2px;
}

.header-actions :deep(.action-caret) {
  width: 12px;
  height: 12px;
  margin-left: 2px;
  vertical-align: -1px;
  opacity: 0.65;
}

.action-divider {
  width: 1px;
  height: 15px;
  margin: 0 5px;
  background-color: var(--color-border-strong);
  opacity: 0.7;
}

@media (max-width: 760px) {
  .page-header {
    flex-direction: column;
    align-items: stretch;
  }

  .header-actions {
    align-self: flex-end;
    margin-top: 0;
  }
}

.detail-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: var(--space-4);
  align-items: start;
}

@media (max-width: 1100px) {
  .detail-grid {
    grid-template-columns: 1fr;
  }
}

.detail-card {
  border-radius: var(--radius-lg);
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.meta-desc {
  margin-bottom: var(--space-3);
}

.source-link {
  margin-right: var(--space-3);
}

.muted {
  color: var(--color-text-tertiary);
}

.remark-save {
  margin-top: var(--space-3);
}

/* 我的批注跟随报告正文上下滚动，保持在可视区域内 */
.remark-card {
  position: sticky;
  top: var(--space-4);
  align-self: start;
}

.version-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.version-item {
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  padding: var(--space-3);
}

.version-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.version-name {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.version-time {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.version-note {
  margin: var(--space-2) 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}
</style>
