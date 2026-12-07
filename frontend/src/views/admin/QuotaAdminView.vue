<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  adjustUserQuota,
  createPlan,
  deletePlan,
  fetchAdminPlans,
  fetchAdminQuotas,
  fetchUserUsage,
  updatePlan,
} from '@/api/quota'
import { isApiError } from '@/request/error'
import { usePagination } from '@/composables/usePagination'
import { useSessionStore } from '@/stores/session'
import { formatDateTime } from '@/utils/format'
import type { AdminQuotaRow, AiPlan, QuotaUsageItem } from '@/types/quota'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

const session = useSessionStore()
const isAdmin = computed(() => session.role === 'ADMIN')

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

// ---------------------------------------------------------------- 额度总览

const { pageNum, pageSize, total, applyPage } = usePagination(20)
const rows = ref<AdminQuotaRow[]>([])
const keyword = ref('')
const loading = ref(false)
const errorMessage = ref('')

const isEmpty = computed(() => !loading.value && !errorMessage.value && rows.value.length === 0)

async function loadQuotas(page = pageNum.value): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchAdminQuotas({
      keyword: keyword.value,
      pageNum: page,
      pageSize: pageSize.value,
    })
    rows.value = result.records
    applyPage(result)
  } catch (error) {
    rows.value = []
    total.value = 0
    errorMessage.value = messageOf(error, '额度列表加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function handleSearch(): void {
  void loadQuotas(1)
}

function handleReset(): void {
  keyword.value = ''
  void loadQuotas(1)
}

function handlePageChange(value: number): void {
  if (value === pageNum.value) {
    return
  }
  void loadQuotas(value)
}

// ---------------------------------------------------------------- 套餐列表

const plans = ref<AiPlan[]>([])
const plansLoading = ref(false)
const plansError = ref('')

async function loadPlans(): Promise<void> {
  plansLoading.value = true
  plansError.value = ''
  try {
    plans.value = await fetchAdminPlans()
  } catch (error) {
    plans.value = []
    plansError.value = messageOf(error, '套餐列表加载失败，请稍后重试')
  } finally {
    plansLoading.value = false
  }
}

// ---------------------------------------------------------------- 调整额度

const adjustVisible = ref(false)
const adjustTarget = ref<AdminQuotaRow | null>(null)
const adjusting = ref(false)
/** 数字输入框可能回传 undefined，提交时统一收敛为 null 表示「不修改」 */
const adjustForm = reactive<{ planId: number | null; monthlyQuota: number | undefined }>({
  planId: null,
  monthlyQuota: 0,
})

function openAdjust(row: AdminQuotaRow): void {
  adjustTarget.value = row
  adjustForm.planId = row.planId
  adjustForm.monthlyQuota = row.monthlyQuota
  adjustVisible.value = true
}

/** 选中套餐时把额度预填为套餐默认值，管理员仍可手工微调 */
function handlePlanChange(value: number | null): void {
  const plan = plans.value.find((item) => item.id === value)
  if (plan) {
    adjustForm.monthlyQuota = plan.monthlyQuota
  }
}

async function submitAdjust(): Promise<void> {
  if (!adjustTarget.value) {
    return
  }
  adjusting.value = true
  try {
    await adjustUserQuota(adjustTarget.value.userId, {
      planId: adjustForm.planId,
      monthlyQuota: adjustForm.monthlyQuota ?? null,
    })
    ElMessage.success('额度已更新')
    adjustVisible.value = false
    await loadQuotas()
  } catch (error) {
    ElMessage.error(messageOf(error, '额度调整失败'))
  } finally {
    adjusting.value = false
  }
}

// ---------------------------------------------------------------- 用量流水

const usageVisible = ref(false)
const usageTarget = ref<AdminQuotaRow | null>(null)
const usageRows = ref<QuotaUsageItem[]>([])
const usageLoading = ref(false)
const usageError = ref('')
const usageTotal = ref(0)
const usagePage = ref(1)
const usagePageSize = 10

async function loadUsage(page = 1): Promise<void> {
  if (!usageTarget.value) {
    return
  }
  usageLoading.value = true
  usageError.value = ''
  try {
    const result = await fetchUserUsage(usageTarget.value.userId, page, usagePageSize)
    usageRows.value = result.records
    usageTotal.value = result.total
    usagePage.value = result.pageNum
  } catch (error) {
    usageRows.value = []
    usageTotal.value = 0
    usageError.value = messageOf(error, '用量流水加载失败')
  } finally {
    usageLoading.value = false
  }
}

function openUsage(row: AdminQuotaRow): void {
  usageTarget.value = row
  usageRows.value = []
  usageTotal.value = 0
  usageVisible.value = true
  void loadUsage(1)
}

function handleUsagePageChange(value: number): void {
  void loadUsage(value)
}

// ---------------------------------------------------------------- 套餐编辑

const planDialogVisible = ref(false)
const editingPlan = ref<AiPlan | null>(null)
const planSubmitting = ref(false)
const planForm = reactive<{
  code: string
  name: string
  description: string
  monthlyQuota: number | undefined
  price: number | undefined
  active: boolean
  sortNo: number | undefined
}>({
  code: '',
  name: '',
  description: '',
  monthlyQuota: 200,
  price: 0,
  active: true,
  sortNo: 0,
})

function resetPlanForm(): void {
  planForm.code = ''
  planForm.name = ''
  planForm.description = ''
  planForm.monthlyQuota = 200
  planForm.price = 0
  planForm.active = true
  planForm.sortNo = 0
}

function openCreatePlan(): void {
  editingPlan.value = null
  resetPlanForm()
  planDialogVisible.value = true
}

function openEditPlan(plan: AiPlan): void {
  editingPlan.value = plan
  planForm.code = plan.code
  planForm.name = plan.name
  planForm.description = plan.description ?? ''
  planForm.monthlyQuota = plan.monthlyQuota
  planForm.price = plan.price
  planForm.active = plan.active
  planForm.sortNo = plan.sortNo
  planDialogVisible.value = true
}

async function submitPlan(): Promise<void> {
  if (!planForm.code.trim() || !planForm.name.trim()) {
    ElMessage.warning('请填写套餐编码与名称')
    return
  }
  planSubmitting.value = true
  const payload = {
    code: planForm.code.trim(),
    name: planForm.name.trim(),
    description: planForm.description.trim() || null,
    monthlyQuota: planForm.monthlyQuota ?? 0,
    price: planForm.price ?? 0,
    active: planForm.active ? 1 : 0,
    sortNo: planForm.sortNo ?? 0,
  }
  try {
    if (editingPlan.value) {
      await updatePlan(editingPlan.value.id, payload)
      ElMessage.success('套餐已更新')
    } else {
      await createPlan(payload)
      ElMessage.success('套餐已创建')
    }
    planDialogVisible.value = false
    await loadPlans()
  } catch (error) {
    ElMessage.error(messageOf(error, '套餐保存失败'))
  } finally {
    planSubmitting.value = false
  }
}

async function removePlan(plan: AiPlan): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `删除后「${plan.name}」不再出现在可选套餐中，已分配的历史额度保留。确认删除？`,
      '删除套餐',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deletePlan(plan.id)
    ElMessage.success('套餐已删除')
    await loadPlans()
  } catch (error) {
    ElMessage.error(messageOf(error, '套餐删除失败'))
  }
}

onMounted(() => {
  if (!isAdmin.value) {
    return
  }
  void loadQuotas(1)
  void loadPlans()
})
</script>

<template>
  <section class="quota-admin">
    <header class="page-header">
      <div>
        <h2 class="page-title">AI 额度管理</h2>
        <p class="page-desc">
          查看用户当月 AI 调用额度、调整套餐与额度上限，并维护可选套餐；所有写操作都会写入审计日志。
        </p>
      </div>
      <el-button type="primary" :disabled="!isAdmin" @click="openCreatePlan">新建套餐</el-button>
    </header>

    <el-alert
      v-if="!isAdmin"
      title="仅管理员可访问"
      description="当前账号不是管理员，无法查看或调整用户 AI 额度，请联系系统管理员。"
      type="warning"
      :closable="false"
      show-icon
    />

    <template v-else>
      <el-card shadow="never" class="quota-card">
        <template #header>
          <div class="card-header">
            <span>用户额度总览</span>
            <span class="card-count">按邮箱或昵称搜索</span>
          </div>
        </template>

        <div class="toolbar">
          <el-input
            v-model="keyword"
            class="toolbar-search"
            placeholder="搜索邮箱或昵称"
            clearable
            @keyup.enter="handleSearch"
            @clear="handleReset"
          />
          <el-button type="primary" :loading="loading" @click="handleSearch">查询</el-button>
          <el-button :disabled="loading" @click="handleReset">重置</el-button>
        </div>

        <StateWrapper
          :loading="loading"
          :error="errorMessage"
          :empty="isEmpty"
          @retry="loadQuotas()"
        >
          <template #loading>
            <LoadingSkeleton :rows="6" />
          </template>
          <template #error>
            <ErrorState :message="errorMessage" @retry="loadQuotas()" />
          </template>
          <template #empty>
            <EmptyState
              title="没有匹配的用户"
              :description="
                keyword.trim() ? '换个关键词试试，或重置搜索条件' : '暂无用户额度数据'
              "
            />
          </template>

          <el-table :data="rows" size="small" empty-text="暂无用户额度数据">
            <el-table-column label="用户" min-width="200">
              <template #default="{ row }">
                <div class="user-cell">
                  <span class="user-name">{{ row.displayName }}</span>
                  <span class="user-mail">{{ row.email }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="套餐" width="140">
              <template #default="{ row }">
                <el-tag v-if="row.planName" size="small" type="info">{{ row.planName }}</el-tag>
                <span v-else class="muted">未开通</span>
              </template>
            </el-table-column>
            <el-table-column label="已用 / 额度" width="140">
              <template #default="{ row }">
                <span v-if="row.planName">{{ row.usedQuota }} / {{ row.monthlyQuota }}</span>
                <span v-else class="muted">-</span>
              </template>
            </el-table-column>
            <el-table-column label="剩余" width="90">
              <template #default="{ row }">
                <span v-if="row.planName">{{ row.remaining }}</span>
                <span v-else class="muted">-</span>
              </template>
            </el-table-column>
            <el-table-column label="统计周期" min-width="190">
              <template #default="{ row }">
                <span v-if="row.periodStart">{{ row.periodStart }} 至 {{ row.periodEnd }}</span>
                <span v-else class="muted">-</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="180" fixed="right">
              <template #default="{ row }">
                <el-button size="small" @click="openAdjust(row)">调整额度</el-button>
                <el-button size="small" text @click="openUsage(row)">用量</el-button>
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

      <el-card shadow="never" class="quota-card">
        <template #header>
          <div class="card-header">
            <span>套餐管理</span>
            <div class="card-actions">
              <el-button size="small" :loading="plansLoading" @click="loadPlans">刷新</el-button>
              <el-button size="small" type="primary" plain @click="openCreatePlan">新建套餐</el-button>
            </div>
          </div>
        </template>

        <el-alert v-if="plansError" :title="plansError" type="error" :closable="false" show-icon />
        <EmptyState
          v-else-if="!plansLoading && plans.length === 0"
          title="暂无套餐"
          description="新建套餐后，用户即可在「AI 额度」页切换"
        />
        <el-table v-else v-loading="plansLoading" :data="plans" size="small" empty-text="暂无套餐">
          <el-table-column prop="code" label="编码" width="120" />
          <el-table-column prop="name" label="名称" width="140" />
          <el-table-column label="月度额度" width="110">
            <template #default="{ row }">{{ row.monthlyQuota }}</template>
          </el-table-column>
          <el-table-column label="价格（元）" width="110">
            <template #default="{ row }">￥{{ row.price }}</template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="row.active ? 'success' : 'info'">
                {{ row.active ? '启用' : '停用' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="sortNo" label="排序" width="80" />
          <el-table-column prop="description" label="说明" min-width="220" show-overflow-tooltip />
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button size="small" @click="openEditPlan(row)">编辑</el-button>
              <el-button size="small" text type="danger" @click="removePlan(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </template>

    <el-dialog v-model="adjustVisible" title="调整额度" width="420px">
      <p v-if="adjustTarget" class="dialog-hint">
        目标用户：{{ adjustTarget.displayName }}（{{ adjustTarget.email }}）
      </p>
      <el-form label-width="90px" label-position="left">
        <el-form-item label="套餐">
          <el-select
            v-model="adjustForm.planId"
            placeholder="保持当前套餐"
            clearable
            class="full-width"
            @change="handlePlanChange"
          >
            <el-option
              v-for="plan in plans"
              :key="plan.id"
              :label="`${plan.name}（${plan.monthlyQuota} 次/月）`"
              :value="plan.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="月度额度">
          <el-input-number v-model="adjustForm.monthlyQuota" :min="0" :step="50" class="full-width" />
        </el-form-item>
      </el-form>
      <p class="dialog-hint">调整后立即生效，当月已用量保持不变；已用超过新额度时剩余按 0 计算。</p>
      <template #footer>
        <el-button @click="adjustVisible = false">取消</el-button>
        <el-button type="primary" :loading="adjusting" @click="submitAdjust">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="usageVisible" title="用量流水" width="640px">
      <p v-if="usageTarget" class="dialog-hint">
        目标用户：{{ usageTarget.displayName }}（{{ usageTarget.email }}）
      </p>
      <el-alert v-if="usageError" :title="usageError" type="error" :closable="false" show-icon />
      <EmptyState
        v-else-if="!usageLoading && usageRows.length === 0"
        title="暂无用量记录"
        description="该用户当月还没有 AI 调用记录"
      />
      <el-table v-else v-loading="usageLoading" :data="usageRows" size="small" empty-text="暂无用量记录">
        <el-table-column label="时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column prop="businessType" label="业务类型" width="150" show-overflow-tooltip />
        <el-table-column prop="amount" label="消耗" width="80" />
        <el-table-column label="备注" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.note || row.modelName || '-' }}</template>
        </el-table-column>
      </el-table>
      <div v-if="usageTotal > 0" class="pager">
        <el-pagination
          :current-page="usagePage"
          :page-size="usagePageSize"
          :total="usageTotal"
          layout="total, prev, pager, next"
          background
          @current-change="handleUsagePageChange"
        />
      </div>
    </el-dialog>

    <el-dialog
      v-model="planDialogVisible"
      :title="editingPlan ? '编辑套餐' : '新建套餐'"
      width="520px"
    >
      <el-form label-width="90px" label-position="left">
        <el-form-item label="编码">
          <el-input v-model="planForm.code" maxlength="32" placeholder="如 PRO，保存时统一转大写" />
        </el-form-item>
        <el-form-item label="名称">
          <el-input v-model="planForm.name" maxlength="64" placeholder="如 专业版" />
        </el-form-item>
        <el-form-item label="月度额度">
          <el-input-number v-model="planForm.monthlyQuota" :min="0" :step="100" class="full-width" />
        </el-form-item>
        <el-form-item label="价格（元）">
          <el-input-number
            v-model="planForm.price"
            :min="0"
            :precision="2"
            :step="1"
            class="full-width"
          />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="planForm.sortNo" :min="0" :step="10" class="full-width" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="planForm.active" />
        </el-form-item>
        <el-form-item label="说明">
          <el-input
            v-model="planForm.description"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="简要说明套餐适用场景"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="planDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="planSubmitting" @click="submitPlan">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.quota-admin {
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

.quota-card {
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

.card-actions {
  display: flex;
  gap: var(--space-2);
}

.toolbar {
  display: flex;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
}

.toolbar-search {
  width: 280px;
}

.user-cell {
  display: flex;
  flex-direction: column;
  line-height: var(--line-height-tight);
}

.user-name {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.user-mail {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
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

.full-width {
  width: 100%;
}
</style>
