<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchAdminReports, handleReport } from '@/api/moderation'
import { isApiError } from '@/request/error'
import type { ReportItem, ReportStatus } from '@/types/moderation'
import {
  REPORT_RESOURCE_LABELS,
  REPORT_STATUS_LABELS,
} from '@/types/moderation'
import { formatDateTime } from '@/utils/format'
import EmptyState from '@/components/common/EmptyState.vue'

const PAGE_SIZE = 10

const statusFilter = ref<ReportStatus | ''>('PENDING')
const rows = ref<ReportItem[]>([])
const loading = ref(false)
const errorMessage = ref('')
const pageNum = ref(1)
const total = ref(0)

const handleVisible = ref(false)
const handling = ref(false)
const target = ref<ReportItem | null>(null)
const handleForm = reactive({ action: 'TAKE_DOWN' as 'TAKE_DOWN' | 'DISMISS', note: '' })

const isEmpty = computed(() => !loading.value && !errorMessage.value && rows.value.length === 0)

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function statusTagType(status: ReportStatus): 'warning' | 'success' | 'info' {
  if (status === 'RESOLVED') {
    return 'success'
  }
  return status === 'DISMISSED' ? 'info' : 'warning'
}

function resourceLabel(type: string): string {
  return REPORT_RESOURCE_LABELS[type as keyof typeof REPORT_RESOURCE_LABELS] ?? type
}

function statusLabel(status: string): string {
  return REPORT_STATUS_LABELS[status as keyof typeof REPORT_STATUS_LABELS] ?? status
}

async function loadReports(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchAdminReports({
      status: statusFilter.value,
      pageNum: pageNum.value,
      pageSize: PAGE_SIZE,
    })
    rows.value = result.records
    total.value = result.total
  } catch (error) {
    rows.value = []
    total.value = 0
    errorMessage.value = messageOf(error, '举报列表加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function handleFilterChange(): void {
  pageNum.value = 1
  void loadReports()
}

function openHandle(row: ReportItem): void {
  target.value = row
  handleForm.action = 'TAKE_DOWN'
  handleForm.note = ''
  handleVisible.value = true
}

async function submitHandle(): Promise<void> {
  if (!target.value || handling.value) {
    return
  }
  if (!handleForm.note.trim()) {
    ElMessage.warning('请填写处理说明')
    return
  }
  handling.value = true
  try {
    await handleReport(target.value.id, {
      action: handleForm.action,
      note: handleForm.note.trim(),
    })
    ElMessage.success(handleForm.action === 'TAKE_DOWN' ? '举报已成立，资源已处理' : '举报已驳回')
    handleVisible.value = false
    await loadReports()
  } catch (error) {
    ElMessage.error(messageOf(error, '处理失败，请稍后重试'))
  } finally {
    handling.value = false
  }
}

onMounted(loadReports)
</script>

<template>
  <section class="report-admin">
    <header class="page-header">
      <h2 class="page-title">举报处理</h2>
      <p class="page-desc">
        查看用户举报并决定是否下架知识条目或科研成果；处理结果会通知举报人并写入审计日志。
      </p>
    </header>

    <div class="toolbar">
      <el-radio-group v-model="statusFilter" @change="handleFilterChange">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button value="PENDING">待处理</el-radio-button>
        <el-radio-button value="RESOLVED">已下架</el-radio-button>
        <el-radio-button value="DISMISSED">已驳回</el-radio-button>
      </el-radio-group>
      <el-button :loading="loading" @click="loadReports">刷新</el-button>
    </div>

    <el-alert v-if="errorMessage" :title="errorMessage" type="error" show-icon :closable="false" />

    <el-card shadow="never" class="report-card">
      <EmptyState
        v-if="isEmpty"
        title="暂无举报"
        description="当前筛选条件下没有举报记录"
      />
      <el-table v-else v-loading="loading" :data="rows" size="small">
        <el-table-column label="资源" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="resource-type">{{ resourceLabel(row.resourceType) }}</span>
            <span class="resource-title">{{ row.resourceTitle || `#${row.resourceId}` }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="reason" label="原因" width="150" show-overflow-tooltip />
        <el-table-column prop="description" label="说明" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">{{ row.description || '-' }}</template>
        </el-table-column>
        <el-table-column label="举报人" width="120">
          <template #default="{ row }">{{ row.reporterName }}</template>
        </el-table-column>
        <el-table-column label="时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagType(row.status)">
              {{ statusLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.status === 'PENDING'"
              size="small"
              type="primary"
              @click="openHandle(row)"
            >
              处理
            </el-button>
            <span v-else class="muted">{{ row.handlerName || '-' }}</span>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="total > PAGE_SIZE" class="pager">
        <el-pagination
          v-model:current-page="pageNum"
          :page-size="PAGE_SIZE"
          :total="total"
          layout="prev, pager, next, total"
          @current-change="loadReports"
        />
      </div>
    </el-card>

    <el-dialog v-model="handleVisible" title="处理举报" width="520px">
      <p v-if="target" class="dialog-hint">
        {{ resourceLabel(target.resourceType) }}：{{ target.resourceTitle || `#${target.resourceId}` }}
      </p>
      <el-form label-width="90px" label-position="left">
        <el-form-item label="处理动作">
          <el-radio-group v-model="handleForm.action">
            <el-radio-button value="TAKE_DOWN">下架资源</el-radio-button>
            <el-radio-button value="DISMISS">驳回举报</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="处理说明">
          <el-input
            v-model="handleForm.note"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="说明处理依据，将通知举报人"
          />
        </el-form-item>
      </el-form>
      <p class="dialog-hint">
        知识条目与科研成果会执行软删除；文献为全局资源，仅记录处理结论。
      </p>
      <template #footer>
        <el-button @click="handleVisible = false">取消</el-button>
        <el-button type="primary" :loading="handling" @click="submitHandle">确认处理</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.report-admin {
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

.report-card {
  border-radius: var(--radius-lg);
}

.resource-type {
  margin-right: var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.resource-title {
  color: var(--color-text-primary);
}

.muted {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-3);
}

.dialog-hint {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
