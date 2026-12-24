<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { cancelZoteroImportJob, fetchZoteroImportJob, retryZoteroImportJob } from '@/api/zotero'
import { isApiError } from '@/request/error'
import type {
  ZoteroImportJobDetail,
  ZoteroImportJobItem,
  ZoteroImportJobStatus,
} from '@/types/zotero'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import EmptyState from '@/components/common/EmptyState.vue'

/**
 * Zotero 导入进度与结果：轮询批次详情，展示进度条、成功/跳过/失败统计与逐条结果，
 * 支持取消进行中任务、重试失败条目；终态提供查看项目文献入口。
 */
const props = defineProps<{ jobId: number }>()

const POLL_INTERVAL_MS = 1500
const PAGE_SIZE = 20

const detail = ref<ZoteroImportJobDetail | null>(null)
const loading = ref(false)
const error = ref('')
const page = ref(1)
const busy = ref('')
let timer = 0

const job = computed(() => detail.value?.job ?? null)
const items = computed(() => detail.value?.items ?? [])
const itemTotal = computed(() => detail.value?.itemTotal ?? 0)
const totalPages = computed(() => Math.max(1, Math.ceil(itemTotal.value / PAGE_SIZE)))
const isActive = computed(() => job.value?.status === 'PENDING' || job.value?.status === 'RUNNING')
const isTerminal = computed(() => Boolean(job.value) && !isActive.value)
const canRetry = computed(
  () =>
    job.value !== null &&
    (job.value.status === 'FAILED' || job.value.status === 'PARTIAL_SUCCESS') &&
    job.value.failedCount > 0,
)
const progressPercent = computed(() => {
  if (!job.value) {
    return 0
  }
  if (job.value.status === 'SUCCEEDED') {
    return 100
  }
  if (job.value.totalItems <= 0) {
    return isActive.value ? 5 : 100
  }
  return Math.min(100, Math.round((job.value.processedItems / job.value.totalItems) * 100))
})

function resolveError(err: unknown, fallback: string): string {
  return isApiError(err) && err.message ? err.message : fallback
}

function stopPolling(): void {
  if (timer) {
    window.clearTimeout(timer)
    timer = 0
  }
}

function schedulePoll(): void {
  stopPolling()
  timer = window.setTimeout(() => {
    void load(false)
  }, POLL_INTERVAL_MS)
}

async function load(showLoading = true): Promise<void> {
  if (showLoading) {
    loading.value = true
  }
  error.value = ''
  try {
    const result = await fetchZoteroImportJob(props.jobId, page.value, PAGE_SIZE)
    detail.value = result
    if (result.job.status === 'PENDING' || result.job.status === 'RUNNING') {
      schedulePoll()
    } else {
      stopPolling()
    }
  } catch (err) {
    error.value = resolveError(err, '加载导入进度失败')
    stopPolling()
  } finally {
    loading.value = false
  }
}

function goPage(target: number): void {
  if (target < 1 || target > totalPages.value || loading.value) {
    return
  }
  page.value = target
  void load()
}

async function handleCancel(): Promise<void> {
  try {
    await ElMessageBox.confirm(
      '取消后已处理的条目保留，未处理的条目不再导入。确认取消？',
      '取消导入',
      { type: 'warning', confirmButtonText: '取消任务', cancelButtonText: '继续导入' },
    )
  } catch {
    return
  }
  busy.value = 'cancel'
  try {
    await cancelZoteroImportJob(props.jobId)
    ElMessage.success('导入任务已取消')
    await load(false)
  } catch (err) {
    ElMessage.error(resolveError(err, '取消失败，请稍后重试'))
  } finally {
    busy.value = ''
  }
}

async function handleRetry(): Promise<void> {
  if (busy.value) {
    return
  }
  busy.value = 'retry'
  try {
    await retryZoteroImportJob(props.jobId)
    ElMessage.success('已重新投递失败条目')
    await load(false)
  } catch (err) {
    ElMessage.error(resolveError(err, '重试失败，请稍后重试'))
  } finally {
    busy.value = ''
  }
}

function statusLabel(status: ZoteroImportJobStatus): string {
  switch (status) {
    case 'PENDING':
      return '排队中'
    case 'RUNNING':
      return '导入中'
    case 'SUCCEEDED':
      return '已完成'
    case 'PARTIAL_SUCCESS':
      return '部分成功'
    case 'FAILED':
      return '导入失败'
    case 'CANCELLED':
      return '已取消'
    default:
      return status
  }
}

function statusTagType(
  status: ZoteroImportJobStatus,
): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (status === 'SUCCEEDED') {
    return 'success'
  }
  if (status === 'PARTIAL_SUCCESS') {
    return 'warning'
  }
  if (status === 'FAILED') {
    return 'danger'
  }
  if (status === 'CANCELLED') {
    return 'info'
  }
  return 'primary'
}

function itemStatusLabel(status: ZoteroImportJobItem['status']): string {
  switch (status) {
    case 'PENDING':
      return '待处理'
    case 'SUCCEEDED':
      return '成功'
    case 'SKIPPED':
      return '跳过'
    case 'FAILED':
      return '失败'
    default:
      return status
  }
}

function itemStatusTagType(status: ZoteroImportJobItem['status']): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'SUCCEEDED') {
    return 'success'
  }
  if (status === 'SKIPPED') {
    return 'warning'
  }
  if (status === 'FAILED') {
    return 'danger'
  }
  return 'info'
}

function itemNote(item: ZoteroImportJobItem): string {
  if (item.errorMessage) {
    return item.errorMessage
  }
  if (item.errorCode === 'NO_PDF') {
    return '该条目没有可下载的 PDF 附件，仅导入元数据'
  }
  return ''
}

watch(
  () => props.jobId,
  () => {
    detail.value = null
    page.value = 1
    stopPolling()
    void load()
  },
)

onMounted(() => {
  void load()
})

onBeforeUnmount(() => {
  stopPolling()
})
</script>

<template>
  <div class="import-progress" data-feature="zotero.import.progress">
    <el-alert
      v-if="error"
      :title="error"
      type="error"
      :closable="false"
      show-icon
      class="progress-alert"
    />
    <LoadingSkeleton v-if="loading && !detail" :rows="3" />
    <template v-else-if="job">
      <div class="progress-head">
        <div class="progress-title">
          <span class="job-title">导入批次 #{{ job.id }}</span>
          <el-tag size="small" :type="statusTagType(job.status)">{{ statusLabel(job.status) }}</el-tag>
        </div>
        <div class="progress-actions">
          <el-button v-if="isActive" size="small" :loading="busy === 'cancel'" @click="handleCancel">
            取消任务
          </el-button>
          <el-button
            v-if="canRetry"
            size="small"
            type="primary"
            :loading="busy === 'retry'"
            @click="handleRetry"
          >
            重试失败条目
          </el-button>
          <RouterLink v-if="isTerminal" :to="`/projects/${job.projectId}/literature`">
            <el-button size="small" link type="primary">查看项目文献</el-button>
          </RouterLink>
        </div>
      </div>

      <el-progress
        :percentage="progressPercent"
        :status="
          job.status === 'FAILED' ? 'exception' : job.status === 'SUCCEEDED' ? 'success' : undefined
        "
        :stroke-width="8"
      />
      <div class="progress-stats">
        <span>总计 {{ job.totalItems }}</span>
        <span>已处理 {{ job.processedItems }}</span>
        <span class="is-success">成功 {{ job.successCount }}</span>
        <span class="is-warn">跳过 {{ job.skippedCount }}</span>
        <span class="is-danger">失败 {{ job.failedCount }}</span>
      </div>

      <el-alert
        v-if="job.errorSummary"
        :title="job.errorSummary"
        type="error"
        :closable="false"
        show-icon
        class="progress-alert"
      />

      <div class="items-block">
        <div class="items-head">
          <span class="items-title">逐条结果</span>
          <span class="items-total">共 {{ itemTotal }} 条</span>
        </div>
        <EmptyState
          v-if="items.length === 0 && !isActive"
          title="暂无条目结果"
          description="该批次没有需要处理的条目"
        />
        <p v-else-if="items.length === 0" class="items-empty">正在准备条目列表…</p>
        <ul v-else class="result-list">
          <li v-for="item in items" :key="item.id" class="result-row">
            <div class="result-main">
              <p class="result-title" :title="item.title || item.externalKey">
                {{ item.title || item.externalKey }}
              </p>
              <p
                v-if="itemNote(item)"
                class="result-note"
                :class="{
                  'is-warn':
                    item.errorCode === 'DUPLICATE_SUSPECTED' || item.errorCode === 'NO_PDF',
                }"
              >
                {{ itemNote(item) }}
              </p>
            </div>
            <el-tag size="small" :type="itemStatusTagType(item.status)">
              {{ itemStatusLabel(item.status) }}
            </el-tag>
          </li>
        </ul>
        <div v-if="itemTotal > PAGE_SIZE" class="pager">
          <el-button size="small" :disabled="page <= 1 || loading" @click="goPage(page - 1)">
            上一页
          </el-button>
          <span class="pager-info">第 {{ page }} / {{ totalPages }} 页</span>
          <el-button
            size="small"
            :disabled="page >= totalPages || loading"
            @click="goPage(page + 1)"
          >
            下一页
          </el-button>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.import-progress {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.progress-alert {
  margin: 0;
}

.progress-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.progress-title {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.job-title {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.progress-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.progress-stats {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.progress-stats .is-success {
  color: var(--color-success);
}

.progress-stats .is-warn {
  color: var(--color-warning);
}

.progress-stats .is-danger {
  color: var(--color-danger);
}

.items-block {
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
}

.items-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--space-2);
}

.items-title {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.items-total {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.items-empty {
  margin: var(--space-3) 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
  text-align: center;
}

.result-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 320px;
  padding: 0;
  margin: 0;
  overflow: auto;
  list-style: none;
}

.result-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.result-main {
  min-width: 0;
}

.result-title {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: 1.5;
  color: var(--color-text-primary);
  overflow-wrap: anywhere;
}

.result-note {
  margin: 2px 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.result-note.is-warn {
  color: var(--color-warning);
}

.pager {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-3);
  margin-top: var(--space-3);
}

.pager-info {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
