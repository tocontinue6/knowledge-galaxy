<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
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
import NavIcon from '@/components/layout/NavIcon.vue'
import ReportContentView from '@/components/report/ReportContentView.vue'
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

const editVisible = ref(false)
const editForm = reactive({ title: '', contentText: '', changeNote: '' })
const savingEdit = ref(false)

const versionVisible = ref(false)
const versions = ref<ReportVersion[]>([])
const versionsLoading = ref(false)
const restoringId = ref<number | null>(null)

const sourceLabel = computed(() =>
  report.value?.reportType === 'LEARNING_PATH' ? '知识节点' : '文献',
)

const sourceLink = (id: number): string =>
  report.value?.reportType === 'LEARNING_PATH' ? `/knowledge/${id}` : `/literature/${id}`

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

function openEdit(): void {
  if (!report.value) {
    return
  }
  editForm.title = report.value.title
  editForm.contentText = JSON.stringify(report.value.content ?? {}, null, 2)
  editForm.changeNote = ''
  editVisible.value = true
}

async function submitEdit(): Promise<void> {
  if (!report.value || savingEdit.value) {
    return
  }
  let content: Record<string, unknown>
  try {
    const parsed: unknown = JSON.parse(editForm.contentText)
    if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) {
      ElMessage.warning('报告正文必须是 JSON 对象')
      return
    }
    content = parsed as Record<string, unknown>
  } catch {
    ElMessage.warning('报告正文不是合法 JSON，请检查后再保存')
    return
  }
  savingEdit.value = true
  try {
    report.value = await updateReport(report.value.id, {
      title: editForm.title.trim() || undefined,
      content,
      changeNote: editForm.changeNote.trim() || undefined,
    })
    editVisible.value = false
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

function goBack(): void {
  void router.push({ name: 'reports' })
}

onMounted(loadReport)
</script>

<template>
  <section class="report-detail">
    <header class="page-header">
      <div class="header-main">
        <el-button link class="back-button" @click="goBack">
          <NavIcon name="arrow" :size="16" />
          返回报告列表
        </el-button>
        <h2 class="page-title">{{ report?.title || '分析报告' }}</h2>
        <p v-if="report" class="page-desc">
          {{ REPORT_TYPE_LABELS[report.reportType] }} · v{{ report.version }} ·
          {{ formatDateTime(report.updatedAt) }}
        </p>
      </div>
      <div v-if="report" class="header-actions">
        <el-button size="small" @click="openEdit">编辑正文</el-button>
        <el-button size="small" @click="openVersions">历史版本</el-button>
        <el-dropdown
          trigger="click"
          :disabled="exporting"
          @command="handleExportCommand"
        >
          <el-button size="small" :loading="exporting">导出</el-button>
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
        <el-button size="small" type="danger" plain @click="handleDelete">删除</el-button>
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

          <EmptyState
            v-if="!report.content || Object.keys(report.content).length === 0"
            title="暂无报告内容"
            description="报告内容为空，可点击「编辑正文」补充"
          />
          <ReportContentView v-else :content="report.content" />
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

    <el-dialog v-model="editVisible" title="编辑报告" width="720px">
      <el-form label-position="top">
        <el-form-item label="报告标题">
          <el-input v-model="editForm.title" maxlength="255" show-word-limit />
        </el-form-item>
        <el-form-item label="报告正文（JSON 对象）">
          <el-input
            v-model="editForm.contentText"
            type="textarea"
            :rows="16"
            class="content-editor"
          />
        </el-form-item>
        <el-form-item label="修改说明（写入版本记录）">
          <el-input v-model="editForm.changeNote" maxlength="500" placeholder="例如：修正实验结论、补充局限性" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingEdit" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>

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
  justify-content: space-between;
  gap: var(--space-3);
  flex-wrap: wrap;
}

.header-main {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.back-button {
  align-self: flex-start;
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  padding: 0;
}

.page-title {
  margin: 0;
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
  align-items: flex-start;
  gap: var(--space-2);
  flex-wrap: wrap;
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

.content-editor :deep(textarea) {
  font-family: var(--font-family-mono, monospace);
  font-size: 12px;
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
