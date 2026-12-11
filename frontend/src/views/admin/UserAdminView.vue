<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { TableInstance } from 'element-plus'
import {
  batchDeleteAdminUsers,
  batchUpdateAdminUserRole,
  batchUpdateAdminUserStatus,
  fetchAdminUsers,
  fetchAdminUserStats,
  resetAdminUserPassword,
  updateAdminUserMentor,
  updateAdminUserStatus,
} from '@/api/admin'
import { isApiError } from '@/request/error'
import { usePagination } from '@/composables/usePagination'
import { useSessionStore } from '@/stores/session'
import { formatDateTime } from '@/utils/format'
import type { AdminUserBatchResult, AdminUserRow, AdminUserStats } from '@/types/admin'
import type { UserRole, UserStatus } from '@/types/auth'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

const session = useSessionStore()
const isAdmin = computed(() => session.role === 'ADMIN')
const currentUserId = computed(() => session.user?.id ?? null)

const ROLE_LABELS: Record<string, string> = {
  ADMIN: '管理员',
  USER: '普通用户',
}

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

// ---------------------------------------------------------------- 统计卡

const stats = ref<AdminUserStats | null>(null)
const statsLoading = ref(false)
const statsError = ref('')

const statCards = computed(() => [
  { label: '总用户', value: stats.value?.total, hint: '未注销账号总数' },
  { label: '正常', value: stats.value?.active, hint: '当前可登录' },
  { label: '禁用', value: stats.value?.disabled, hint: '已禁止登录' },
  { label: '导师', value: stats.value?.mentors, hint: '已认证导师' },
])

async function loadStats(): Promise<void> {
  statsLoading.value = true
  statsError.value = ''
  try {
    stats.value = await fetchAdminUserStats()
  } catch (error) {
    stats.value = null
    statsError.value = messageOf(error, '用户统计加载失败，请稍后重试')
  } finally {
    statsLoading.value = false
  }
}

// ---------------------------------------------------------------- 用户列表

const { pageNum, pageSize, total, applyPage } = usePagination(20)
const rows = ref<AdminUserRow[]>([])
const loading = ref(false)
const errorMessage = ref('')

const keyword = ref('')
const statusFilter = ref<UserStatus | ''>('')
const roleFilter = ref<UserRole | ''>('')
const mentorFilter = ref<'' | 'true' | 'false'>('')

const isEmpty = computed(() => !loading.value && !errorMessage.value && rows.value.length === 0)

function mentorParam(): boolean | null {
  if (mentorFilter.value === '') {
    return null
  }
  return mentorFilter.value === 'true'
}

async function loadUsers(page = pageNum.value): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchAdminUsers({
      keyword: keyword.value,
      status: statusFilter.value,
      role: roleFilter.value,
      mentorVerified: mentorParam(),
      pageNum: page,
      pageSize: pageSize.value,
    })
    rows.value = result.records
    applyPage(result)
  } catch (error) {
    rows.value = []
    total.value = 0
    errorMessage.value = messageOf(error, '用户列表加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function handleSearch(): void {
  void loadUsers(1)
}

function handleReset(): void {
  keyword.value = ''
  statusFilter.value = ''
  roleFilter.value = ''
  mentorFilter.value = ''
  void loadUsers(1)
}

function handlePageChange(value: number): void {
  if (value === pageNum.value) {
    return
  }
  void loadUsers(value)
}

/** 写操作成功后同时刷新列表与统计，避免顶部数字与表格不一致 */
async function refreshAll(): Promise<void> {
  await Promise.all([loadUsers(), loadStats()])
}

// ---------------------------------------------------------------- 启用 / 禁用

async function toggleStatus(row: AdminUserRow): Promise<void> {
  const nextStatus: UserStatus = row.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  const actionLabel = nextStatus === 'DISABLED' ? '禁用' : '启用'
  const description =
    nextStatus === 'DISABLED'
      ? `禁用后「${row.displayName}」将无法登录，确认禁用？`
      : `确认恢复「${row.displayName}」的登录权限？`
  try {
    await ElMessageBox.confirm(description, `${actionLabel}账号`, {
      type: 'warning',
      confirmButtonText: `确认${actionLabel}`,
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await updateAdminUserStatus(row.id, nextStatus)
    ElMessage.success(`已${actionLabel}该账号`)
    await refreshAll()
  } catch (error) {
    ElMessage.error(messageOf(error, `${actionLabel}失败`))
  }
}

// ---------------------------------------------------------------- 导师认证

async function toggleMentor(row: AdminUserRow): Promise<void> {
  const nextVerified = !row.mentorVerified
  const actionLabel = nextVerified ? '设为导师' : '取消导师'
  const description = nextVerified
    ? `确认将「${row.displayName}」设为导师？设为导师后会展示导师认证标识。`
    : `确认取消「${row.displayName}」的导师认证？其创建的小组管理权限会受影响。`
  try {
    await ElMessageBox.confirm(description, actionLabel, {
      type: 'warning',
      confirmButtonText: `确认${actionLabel}`,
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await updateAdminUserMentor(row.id, nextVerified)
    ElMessage.success(nextVerified ? '已设为导师' : '已取消导师认证')
    await refreshAll()
  } catch (error) {
    ElMessage.error(messageOf(error, `${actionLabel}失败`))
  }
}

// ---------------------------------------------------------------- 重置密码

const resetVisible = ref(false)
const resetTarget = ref<AdminUserRow | null>(null)
const resetting = ref(false)
const temporaryPassword = ref('')

async function handleResetPassword(row: AdminUserRow): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `将生成新的临时密码并立即生效，原密码随即失效。确认重置「${row.displayName}」的密码？`,
      '重置密码',
      { type: 'warning', confirmButtonText: '确认重置', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  resetting.value = true
  try {
    const result = await resetAdminUserPassword(row.id)
    resetTarget.value = row
    temporaryPassword.value = result.temporaryPassword
    resetVisible.value = true
    ElMessage.success('密码已重置，请妥善保存临时密码')
  } catch (error) {
    ElMessage.error(messageOf(error, '重置密码失败'))
  } finally {
    resetting.value = false
  }
}

async function copyPassword(): Promise<void> {
  if (!temporaryPassword.value) {
    return
  }
  try {
    await navigator.clipboard.writeText(temporaryPassword.value)
    ElMessage.success('临时密码已复制')
  } catch {
    ElMessage.error('复制失败，请手动选择并复制')
  }
}

// ---------------------------------------------------------------- 批量操作

const tableRef = ref<TableInstance>()
const selectedRows = ref<AdminUserRow[]>([])
const batchProcessing = ref(false)

/** 当前登录管理员不可被批量操作，避免自锁 */
function canSelect(row: AdminUserRow): boolean {
  return row.id !== currentUserId.value
}

function handleSelectionChange(selection: AdminUserRow[]): void {
  selectedRows.value = selection
}

function clearSelection(): void {
  tableRef.value?.clearSelection()
  selectedRows.value = []
}

function selectedIds(): number[] {
  return selectedRows.value.map((row) => row.id)
}

function batchSummary(result: AdminUserBatchResult, actionLabel: string): void {
  const skipped = result.skipped > 0 ? `，跳过 ${result.skipped} 个账号` : ''
  ElMessage.success(`${actionLabel}完成：${result.updated} 个账号生效${skipped}`)
}

async function handleBatchStatus(status: UserStatus): Promise<void> {
  if (selectedRows.value.length === 0 || batchProcessing.value) {
    return
  }
  const actionLabel = status === 'DISABLED' ? '批量禁用' : '批量启用'
  try {
    await ElMessageBox.confirm(
      `将对选中的 ${selectedRows.value.length} 个账号执行「${actionLabel}」，确认继续？`,
      actionLabel,
      { type: 'warning', confirmButtonText: '确认执行', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  batchProcessing.value = true
  try {
    batchSummary(await batchUpdateAdminUserStatus(selectedIds(), status), actionLabel)
    clearSelection()
    await refreshAll()
  } catch (error) {
    ElMessage.error(messageOf(error, `${actionLabel}失败`))
  } finally {
    batchProcessing.value = false
  }
}

async function handleBatchRole(roleCode: UserRole): Promise<void> {
  if (selectedRows.value.length === 0 || batchProcessing.value) {
    return
  }
  const actionLabel = roleCode === 'ADMIN' ? '批量设为管理员' : '批量设为普通用户'
  try {
    await ElMessageBox.confirm(
      `将对选中的 ${selectedRows.value.length} 个账号执行「${actionLabel}」，确认继续？`,
      actionLabel,
      { type: 'warning', confirmButtonText: '确认执行', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  batchProcessing.value = true
  try {
    batchSummary(await batchUpdateAdminUserRole(selectedIds(), roleCode), actionLabel)
    clearSelection()
    await refreshAll()
  } catch (error) {
    ElMessage.error(messageOf(error, `${actionLabel}失败`))
  } finally {
    batchProcessing.value = false
  }
}

async function handleBatchDelete(): Promise<void> {
  if (selectedRows.value.length === 0 || batchProcessing.value) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `注销后选中的 ${selectedRows.value.length} 个账号将无法登录（历史数据保留），确认注销？`,
      '批量注销账号',
      { type: 'warning', confirmButtonText: '确认注销', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  batchProcessing.value = true
  try {
    batchSummary(await batchDeleteAdminUsers(selectedIds()), '批量注销')
    clearSelection()
    await refreshAll()
  } catch (error) {
    ElMessage.error(messageOf(error, '批量注销失败'))
  } finally {
    batchProcessing.value = false
  }
}

onMounted(() => {
  if (!isAdmin.value) {
    return
  }
  void loadUsers(1)
  void loadStats()
})
</script>

<template>
  <section class="user-admin">
    <header class="page-header">
      <div>
        <h2 class="page-title">用户管理</h2>
        <p class="page-desc">
          查看平台账号、维护启用状态与导师认证，并在必要时重置登录密码；所有写操作都会写入审计日志。
        </p>
      </div>
    </header>

    <el-alert
      v-if="!isAdmin"
      title="仅管理员可访问"
      description="当前账号不是管理员，无法查看或维护平台用户，请联系系统管理员。"
      type="warning"
      :closable="false"
      show-icon
    />

    <template v-else>
      <el-alert
        v-if="statsError"
        :title="statsError"
        type="error"
        :closable="false"
        show-icon
      />

      <section class="stat-grid" v-loading="statsLoading">
        <article v-for="card in statCards" :key="card.label" class="stat-card">
          <span class="stat-label">{{ card.label }}</span>
          <span class="stat-value">{{ card.value ?? '—' }}</span>
          <span class="stat-hint">{{ card.hint }}</span>
        </article>
      </section>

      <el-card shadow="never" class="user-card">
        <template #header>
          <div class="card-header">
            <span>用户列表</span>
            <span class="card-count">共 {{ total }} 个账号</span>
          </div>
        </template>

        <div class="toolbar">
          <el-input
            v-model="keyword"
            class="toolbar-search"
            placeholder="搜索昵称或邮箱"
            clearable
            @keyup.enter="handleSearch"
            @clear="handleSearch"
          />
          <el-select v-model="statusFilter" class="toolbar-select" placeholder="全部状态">
            <el-option label="全部状态" value="" />
            <el-option label="正常" value="ACTIVE" />
            <el-option label="已禁用" value="DISABLED" />
          </el-select>
          <el-select v-model="roleFilter" class="toolbar-select" placeholder="全部角色">
            <el-option label="全部角色" value="" />
            <el-option label="管理员" value="ADMIN" />
            <el-option label="普通用户" value="USER" />
          </el-select>
          <el-select v-model="mentorFilter" class="toolbar-select" placeholder="导师认证">
            <el-option label="全部导师状态" value="" />
            <el-option label="已认证导师" value="true" />
            <el-option label="未认证" value="false" />
          </el-select>
          <el-button type="primary" :loading="loading" @click="handleSearch">查询</el-button>
          <el-button :disabled="loading" @click="handleReset">重置</el-button>
        </div>

        <div v-if="selectedRows.length > 0" class="batch-bar">
          <span class="batch-count">已选择 {{ selectedRows.length }} 个账号</span>
          <el-button
            size="small"
            :loading="batchProcessing"
            @click="handleBatchStatus('ACTIVE')"
          >
            批量启用
          </el-button>
          <el-button
            size="small"
            :loading="batchProcessing"
            @click="handleBatchStatus('DISABLED')"
          >
            批量禁用
          </el-button>
          <el-button size="small" :loading="batchProcessing" @click="handleBatchRole('ADMIN')">
            设为管理员
          </el-button>
          <el-button size="small" :loading="batchProcessing" @click="handleBatchRole('USER')">
            设为普通用户
          </el-button>
          <el-button
            size="small"
            type="danger"
            plain
            :loading="batchProcessing"
            @click="handleBatchDelete"
          >
            批量注销
          </el-button>
          <el-button size="small" text @click="clearSelection">取消选择</el-button>
        </div>

        <StateWrapper
          :loading="loading"
          :error="errorMessage"
          :empty="isEmpty"
          @retry="loadUsers()"
        >
          <template #loading>
            <LoadingSkeleton :rows="6" />
          </template>
          <template #error>
            <ErrorState :message="errorMessage" @retry="loadUsers()" />
          </template>
          <template #empty>
            <EmptyState
              title="没有匹配的用户"
              description="换个关键词或调整筛选条件后重试"
            />
          </template>

          <el-table
            ref="tableRef"
            :data="rows"
            size="small"
            empty-text="暂无用户数据"
            @selection-change="handleSelectionChange"
          >
            <el-table-column type="selection" width="46" :selectable="canSelect" />
            <el-table-column label="用户" min-width="150">
              <template #default="{ row }">
                <span class="user-name">{{ row.displayName || '未命名用户' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="邮箱" min-width="200" show-overflow-tooltip>
              <template #default="{ row }">{{ row.email }}</template>
            </el-table-column>
            <el-table-column label="角色" width="100">
              <template #default="{ row }">
                <el-tag size="small" :type="row.roleCode === 'ADMIN' ? 'warning' : 'info'">
                  {{ ROLE_LABELS[row.roleCode] ?? row.roleCode }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="导师认证" width="110">
              <template #default="{ row }">
                <el-tag size="small" :type="row.mentorVerified ? 'success' : 'info'">
                  {{ row.mentorVerified ? '已认证' : '未认证' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="row.status === 'ACTIVE' ? 'success' : 'danger'">
                  {{ row.status === 'ACTIVE' ? '正常' : '已禁用' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="注册时间" width="160">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="最近登录" width="160">
              <template #default="{ row }">
                <span v-if="row.lastLoginAt">{{ formatDateTime(row.lastLoginAt) }}</span>
                <span v-else class="muted">从未登录</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="280" fixed="right">
              <template #default="{ row }">
                <el-button
                  size="small"
                  text
                  :type="row.status === 'ACTIVE' ? 'danger' : 'primary'"
                  :disabled="row.status === 'ACTIVE' && row.id === currentUserId"
                  :title="row.status === 'ACTIVE' && row.id === currentUserId ? '不能禁用当前登录账号' : ''"
                  @click="toggleStatus(row)"
                >
                  {{ row.status === 'ACTIVE' ? '禁用' : '启用' }}
                </el-button>
                <el-button
                  size="small"
                  text
                  :disabled="row.roleCode === 'ADMIN'"
                  :title="row.roleCode === 'ADMIN' ? '管理员账号不支持导师认证标记' : ''"
                  @click="toggleMentor(row)"
                >
                  {{ row.mentorVerified ? '取消导师' : '设为导师' }}
                </el-button>
                <el-button
                  size="small"
                  text
                  :disabled="resetting"
                  @click="handleResetPassword(row)"
                >
                  重置密码
                </el-button>
              </template>
            </el-table-column>
          </el-table>

          <div v-if="total > 0" class="pager">
            <el-pagination
              :current-page="pageNum"
              :page-size="pageSize"
              :total="total"
              layout="total, prev, pager, next"
              background
              @current-change="handlePageChange"
            />
          </div>
        </StateWrapper>
      </el-card>
    </template>

    <el-dialog v-model="resetVisible" title="临时密码" width="420px">
      <p v-if="resetTarget" class="dialog-hint">
        目标用户：{{ resetTarget.displayName }}（{{ resetTarget.email }}）
      </p>
      <div class="password-box">
        <code class="password-text">{{ temporaryPassword }}</code>
        <el-button size="small" @click="copyPassword">复制</el-button>
      </div>
      <p class="dialog-hint">
        临时密码只展示这一次，关闭弹窗后无法再次查看；请尽快转告用户，并建议登录后立即修改密码。
      </p>
      <template #footer>
        <el-button type="primary" @click="resetVisible = false">我已保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.user-admin {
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

.page-title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-xl);
  color: var(--color-text-primary);
}

.page-desc {
  margin: 0;
  max-width: 760px;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: var(--space-3);
}

.stat-card {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.stat-label {
  font-size: var(--font-size-xs);
  letter-spacing: 0.02em;
  color: var(--color-text-tertiary);
}

.stat-value {
  font-family: var(--font-family-display);
  font-size: var(--font-size-2xl);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-tight);
  color: var(--color-text-primary);
}

.stat-hint {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.user-card {
  border-radius: var(--radius-lg);
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.card-count {
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-regular);
  color: var(--color-text-tertiary);
}

.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
}

.toolbar-search {
  width: 240px;
}

.toolbar-select {
  width: 150px;
}

.batch-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.batch-count {
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.user-name {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.muted {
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

.password-box {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.password-text {
  font-family: var(--font-family-mono);
  font-size: var(--font-size-lg);
  letter-spacing: 0.08em;
  color: var(--color-text-primary);
  word-break: break-all;
}
</style>
