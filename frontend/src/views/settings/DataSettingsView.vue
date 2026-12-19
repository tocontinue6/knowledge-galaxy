<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { cleanupTasks, fetchExportSummary } from '@/api/settings'
import { fetchAuditLogs } from '@/api/audit'
import { isApiError } from '@/request/error'
import { useSessionStore } from '@/stores/session'
import { formatDateTime } from '@/utils/format'
import type { AuditLogItem, ExportSummary, TaskCleanupResult } from '@/types/settings'
import SettingsNav from '@/components/settings/SettingsNav.vue'

const session = useSessionStore()
const isAdmin = computed(() => session.role === 'ADMIN')

const exported = ref<ExportSummary | null>(null)
const loadingExport = ref(false)
const cleanupDays = ref(30)
const cleaning = ref(false)
const lastCleanup = ref<TaskCleanupResult | null>(null)

const auditLogs = ref<AuditLogItem[]>([])
const auditLoading = ref(false)
const auditError = ref('')
const auditTotal = ref(0)
const auditPage = ref(1)
const auditPageSize = 20
const auditUserId = ref<number | null>(null)
const auditAction = ref('')
const auditTargetType = ref('')
const auditDateRange = ref<[string, string] | null>(null)

const TARGET_TYPES = ['USER', 'PROJECT', 'KNOWLEDGE', 'AGENT_RUN', 'TASK']

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadExport(): Promise<void> {
  loadingExport.value = true
  try {
    exported.value = await fetchExportSummary()
  } catch (error) {
    ElMessage.error(messageOf(error, '数据概览加载失败'))
  } finally {
    loadingExport.value = false
  }
}

async function handleCleanup(): Promise<void> {
  cleaning.value = true
  try {
    lastCleanup.value = await cleanupTasks(cleanupDays.value)
    ElMessage.success(`已清理 ${lastCleanup.value.removed} 条终态任务`)
  } catch (error) {
    ElMessage.error(messageOf(error, '任务清理失败'))
  } finally {
    cleaning.value = false
  }
}

async function loadAuditLogs(page = 1): Promise<void> {
  auditLoading.value = true
  auditError.value = ''
  try {
    const result = await fetchAuditLogs({
      userId: auditUserId.value ?? undefined,
      action: auditAction.value || undefined,
      targetType: auditTargetType.value || undefined,
      from: auditDateRange.value?.[0],
      to: auditDateRange.value?.[1],
      pageNum: page,
      pageSize: auditPageSize,
    })
    auditLogs.value = result.records
    auditTotal.value = result.total
    auditPage.value = result.pageNum
  } catch (error) {
    auditLogs.value = []
    auditTotal.value = 0
    auditError.value = messageOf(error, '审计日志加载失败')
  } finally {
    auditLoading.value = false
  }
}

function handleAuditSearch(): void {
  void loadAuditLogs(1)
}

function handleAuditPageChange(value: number): void {
  void loadAuditLogs(value)
}

onMounted(() => {
  void loadExport()
  if (isAdmin.value) {
    void loadAuditLogs(1)
  }
})
</script>

<template>
  <section class="settings-page">
    <SettingsNav />
    <header class="page-header">
      <h2 class="page-title">数据设置</h2>
      <p class="page-desc">查看数据规模、清理终态任务；管理员可查询审计日志。</p>
      <RouterLink v-if="isAdmin" to="/admin/quotas" class="admin-link">AI 套餐与额度管理 →</RouterLink>
      <RouterLink v-if="isAdmin" to="/admin/users" class="admin-link">用户管理 →</RouterLink>
      <RouterLink v-if="isAdmin" to="/admin/config" class="admin-link">平台配置 →</RouterLink>
      <RouterLink v-if="isAdmin" to="/admin/graph-projection" class="admin-link">
        图投影监控 →
      </RouterLink>
    </header>

    <div class="settings-grid">
      <el-card shadow="never" class="settings-card">
        <template #header>
          <div class="card-header">
            <span>数据概览</span>
            <el-button size="small" :loading="loadingExport" @click="loadExport">刷新</el-button>
          </div>
        </template>
        <el-descriptions v-if="exported" :column="2" border>
          <el-descriptions-item label="项目">{{ exported.projectCount }}</el-descriptions-item>
          <el-descriptions-item label="文献">{{ exported.paperCount }}</el-descriptions-item>
          <el-descriptions-item label="知识条目">{{ exported.knowledgeCount }}</el-descriptions-item>
          <el-descriptions-item label="会话">{{ exported.conversationCount }}</el-descriptions-item>
        </el-descriptions>
        <p class="card-hint">{{ exported?.note ?? '正在加载数据规模…' }}</p>
        <div class="export-actions">
          <el-button size="small" :loading="loadingExport" @click="loadExport">刷新概览</el-button>
          <RouterLink to="/export">
            <el-button type="primary" plain>导出项目数据</el-button>
          </RouterLink>
        </div>
      </el-card>

      <el-card shadow="never" class="settings-card">
        <template #header>任务清理</template>
        <p class="card-hint">仅清理已结束（完成 / 失败 / 取消）且超过保留期的任务，执行软删除。</p>
        <div class="inline-form">
          <el-select v-model="cleanupDays" class="retention-select">
            <el-option label="保留 7 天" :value="7" />
            <el-option label="保留 30 天" :value="30" />
            <el-option label="保留 90 天" :value="90" />
          </el-select>
          <el-button type="primary" :loading="cleaning" @click="handleCleanup">立即清理</el-button>
        </div>
        <p v-if="lastCleanup" class="card-hint">
          上次清理：保留 {{ lastCleanup.retentionDays }} 天，清理 {{ lastCleanup.removed }} 条
        </p>
      </el-card>
    </div>

    <el-card v-if="isAdmin" shadow="never" class="settings-card">
      <template #header>审计日志（仅管理员）</template>
      <div class="audit-filters">
        <el-input-number
          v-model="auditUserId"
          :min="1"
          :controls="false"
          placeholder="用户 ID"
          class="filter-id"
        />
        <el-input v-model="auditAction" placeholder="动作，如 LOGIN" clearable class="filter-action" />
        <el-select v-model="auditTargetType" placeholder="资源类型" clearable class="filter-type">
          <el-option v-for="type in TARGET_TYPES" :key="type" :label="type" :value="type" />
        </el-select>
        <el-date-picker
          v-model="auditDateRange"
          type="daterange"
          value-format="YYYY-MM-DD"
          range-separator="至"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
          class="filter-date"
        />
        <el-button type="primary" :loading="auditLoading" @click="handleAuditSearch">查询</el-button>
      </div>

      <el-alert v-if="auditError" :title="auditError" type="error" :closable="false" show-icon />
      <el-table v-loading="auditLoading" :data="auditLogs" size="small" empty-text="暂无审计记录">
        <el-table-column label="时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column prop="actorId" label="用户 ID" width="90" />
        <el-table-column prop="action" label="动作" min-width="150" show-overflow-tooltip />
        <el-table-column label="资源" min-width="140">
          <template #default="{ row }">
            {{ row.targetType ?? '-' }}<span v-if="row.targetId"> #{{ row.targetId }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="ip" label="IP" width="130" />
        <el-table-column prop="traceId" label="TraceId" min-width="140" show-overflow-tooltip />
      </el-table>

      <div v-if="auditTotal > 0" class="pager">
        <el-pagination
          :current-page="auditPage"
          :page-size="auditPageSize"
          :total="auditTotal"
          layout="total, prev, pager, next"
          background
          @current-change="handleAuditPageChange"
        />
      </div>
    </el-card>
  </section>
</template>

<style scoped>
.settings-page {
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

.settings-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: var(--space-4);
}

.settings-card {
  border-radius: var(--radius-lg);
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.card-hint {
  margin: var(--space-2) 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.admin-link {
  display: inline-block;
  margin-top: var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  border-bottom: 1px solid var(--color-border-strong);
}

.admin-link:hover {
  color: var(--color-text-primary);
}

.export-actions {
  display: flex;
  gap: var(--space-2);
  margin-top: var(--space-3);
}

.inline-form {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.retention-select {
  width: 140px;
}

.audit-filters {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.filter-id {
  width: 110px;
}

.filter-action {
  width: 180px;
}

.filter-type {
  width: 150px;
}

.filter-date {
  width: 260px;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-3);
}
</style>
