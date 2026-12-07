<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchAvailablePlans, fetchMyQuota } from '@/api/quota'
import {
  cancelPaymentOrder,
  createPaymentOrder,
  fetchMyPaymentOrders,
} from '@/api/payment'
import { isApiError } from '@/request/error'
import type { AiPlan, MyQuota } from '@/types/quota'
import type { PaymentOrder } from '@/types/payment'
import { PAYMENT_STATUS_LABELS } from '@/types/payment'
import { formatDateTime } from '@/utils/format'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

const router = useRouter()
const loading = ref(true)
const errorMessage = ref('')
const quota = ref<MyQuota | null>(null)
const plans = ref<AiPlan[]>([])
const creatingPlanId = ref<number | null>(null)
const paymentMethod = ref<'SANDBOX' | 'ALIPAY'>('SANDBOX')
const orders = ref<PaymentOrder[]>([])
const ordersLoading = ref(false)
const cancellingNo = ref<string | null>(null)

/** 业务类型中文名，未知枚举原样展示，避免新增场景丢失信息 */
const BUSINESS_TYPE_LABELS: Record<string, string> = {
  CHAT: '对话问答',
  PAPER_SUMMARY: '文献摘要',
  KNOWLEDGE_EXTRACT: '知识抽取',
  EMBEDDING: '向量化',
  AGENT_RUN: '智能体运行',
}

const isEmpty = computed(
  () => !loading.value && !errorMessage.value && quota.value?.recentUsage.length === 0,
)

const usedPercent = computed(() => {
  if (!quota.value || quota.value.monthlyQuota <= 0) {
    return 0
  }
  return Math.min(Math.round((quota.value.usedQuota / quota.value.monthlyQuota) * 100), 100)
})

const progressStatus = computed<'' | 'warning' | 'exception'>(() => {
  if (usedPercent.value >= 100) {
    return 'exception'
  }
  return usedPercent.value >= 80 ? 'warning' : ''
})

/** 当前套餐若已在该用户的额度里，把购买按钮标为"当前套餐" */
const currentPlanId = computed(() => quota.value?.planId ?? null)

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function businessTypeLabel(value: string): string {
  return BUSINESS_TYPE_LABELS[value] ?? value
}

function statusTagType(status: string): 'success' | 'warning' | 'info' {
  if (status === 'PAID') {
    return 'success'
  }
  return status === 'PENDING' ? 'warning' : 'info'
}

async function loadQuota(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    quota.value = await fetchMyQuota()
  } catch (error) {
    quota.value = null
    errorMessage.value = messageOf(error, 'AI 额度加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

async function loadPlans(): Promise<void> {
  try {
    plans.value = await fetchAvailablePlans()
  } catch {
    // 套餐列表失败不影响额度展示，购买区提示由空列表自然降级
    plans.value = []
  }
}

async function loadOrders(): Promise<void> {
  ordersLoading.value = true
  try {
    const result = await fetchMyPaymentOrders({ pageNum: 1, pageSize: 10 })
    orders.value = result.records
  } catch {
    orders.value = []
  } finally {
    ordersLoading.value = false
  }
}

/** 下单后进入收银台；0 元套餐后端已直接开通 */
async function handleBuy(plan: AiPlan): Promise<void> {
  if (creatingPlanId.value !== null) {
    return
  }
  creatingPlanId.value = plan.id
  try {
    const order = await createPaymentOrder(plan.id, paymentMethod.value)
    if (order.status === 'PAID') {
      ElMessage.success('套餐已开通，当月额度已更新')
      await Promise.all([loadQuota(), loadOrders()])
      return
    }
    await router.push({ name: 'cashier', params: { orderNo: order.orderNo } })
  } catch (error) {
    ElMessage.error(messageOf(error, '下单失败，请稍后重试'))
  } finally {
    creatingPlanId.value = null
  }
}

async function handleCancelOrder(order: PaymentOrder): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认取消订单 ${order.orderNo}？`, '取消订单', {
      type: 'warning',
      confirmButtonText: '取消订单',
      cancelButtonText: '返回',
    })
  } catch {
    return
  }
  cancellingNo.value = order.orderNo
  try {
    await cancelPaymentOrder(order.orderNo)
    ElMessage.success('订单已取消')
    await loadOrders()
  } catch (error) {
    ElMessage.error(messageOf(error, '取消失败，请稍后重试'))
  } finally {
    cancellingNo.value = null
  }
}

function goCashier(order: PaymentOrder): void {
  void router.push({ name: 'cashier', params: { orderNo: order.orderNo } })
}

onMounted(() => {
  void loadQuota()
  void loadPlans()
  void loadOrders()
})
</script>

<template>
  <section class="settings-page">
    <header class="page-header">
      <h2 class="page-title">AI 额度</h2>
      <p class="page-desc">
        查看当月 AI 调用额度与用量流水；购买套餐会生成支付订单，支付成功后当月额度自动更新。
      </p>
    </header>

    <StateWrapper :loading="loading" :error="errorMessage" :empty="false" @retry="loadQuota">
      <template #loading>
        <LoadingSkeleton :rows="4" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadQuota" />
      </template>

      <div v-if="quota" class="settings-grid">
        <el-card shadow="never" class="settings-card">
          <template #header>
            <div class="card-header">
              <span>当月额度</span>
              <el-tag size="small" type="info">{{ quota.planName ?? '未分配套餐' }}</el-tag>
            </div>
          </template>
          <p class="quota-period">
            统计周期：{{ quota.periodStart }} 至 {{ quota.periodEnd }}
          </p>
          <el-progress
            :percentage="usedPercent"
            :status="progressStatus"
            :stroke-width="10"
            class="quota-progress"
          />
          <el-descriptions :column="3" border class="quota-desc">
            <el-descriptions-item label="总额度">{{ quota.monthlyQuota }}</el-descriptions-item>
            <el-descriptions-item label="已用">{{ quota.usedQuota }}</el-descriptions-item>
            <el-descriptions-item label="剩余">{{ quota.remaining }}</el-descriptions-item>
          </el-descriptions>
          <p class="card-hint">
            额度按自然月重置；额度不足时 AI 调用会返回「AI 额度不足」，可切换更高额度套餐。
          </p>
        </el-card>

        <el-card shadow="never" class="settings-card">
          <template #header>
            <div class="card-header">
              <span>购买套餐</span>
              <el-radio-group v-model="paymentMethod" size="small">
                <el-radio-button value="SANDBOX">沙箱</el-radio-button>
                <el-radio-button value="ALIPAY">支付宝</el-radio-button>
              </el-radio-group>
            </div>
          </template>
          <p v-if="plans.length === 0" class="card-hint">
            暂无可购买套餐，请联系管理员检查套餐配置。
          </p>
          <ul v-else class="plan-list">
            <li v-for="plan in plans" :key="plan.id" class="plan-item">
              <div class="plan-info">
                <span class="plan-name">{{ plan.name }}</span>
                <span class="plan-meta">
                  {{ plan.monthlyQuota }} 次/月 ·
                  {{ plan.price > 0 ? `￥${plan.price}` : '免费' }}
                </span>
                <span class="plan-desc">{{ plan.description || '暂无说明' }}</span>
              </div>
              <el-button
                size="small"
                type="primary"
                :loading="creatingPlanId === plan.id"
                @click="handleBuy(plan)"
              >
                {{ plan.id === currentPlanId ? '续费/重新购买' : plan.price > 0 ? '购买' : '立即开通' }}
              </el-button>
            </li>
          </ul>
          <p class="card-hint">
            沙箱网关确认支付即可开通，不产生真实扣款；支付宝需管理员配置 appId 与密钥，支付结果以支付宝异步通知为准。
          </p>
        </el-card>
      </div>

      <el-card v-if="quota" shadow="never" class="settings-card">
        <template #header>最近用量</template>
        <EmptyState
          v-if="isEmpty"
          title="暂无用量记录"
          description="发起 AI 对话、文献摘要或知识抽取后，这里会记录每次消耗"
        />
        <el-table v-else :data="quota.recentUsage" size="small" empty-text="暂无用量记录">
          <el-table-column label="时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="业务类型" width="140">
            <template #default="{ row }">{{ businessTypeLabel(row.businessType) }}</template>
          </el-table-column>
          <el-table-column prop="amount" label="消耗额度" width="100" />
          <el-table-column label="备注" min-width="200" show-overflow-tooltip>
            <template #default="{ row }">{{ row.note || row.modelName || '-' }}</template>
          </el-table-column>
        </el-table>
      </el-card>

      <el-card shadow="never" class="settings-card" v-loading="ordersLoading">
        <template #header>我的订单</template>
        <EmptyState
          v-if="!ordersLoading && orders.length === 0"
          title="暂无支付订单"
          description="购买套餐后，订单会出现在这里"
        />
        <el-table v-else :data="orders" size="small" empty-text="暂无支付订单">
          <el-table-column prop="orderNo" label="订单号" min-width="220" show-overflow-tooltip />
          <el-table-column prop="planName" label="套餐" width="140" show-overflow-tooltip />
          <el-table-column label="金额" width="100">
            <template #default="{ row }">￥{{ row.amount }}</template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="statusTagType(row.status)">
                {{ PAYMENT_STATUS_LABELS[row.status as keyof typeof PAYMENT_STATUS_LABELS] }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="创建时间" width="160">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="170">
            <template #default="{ row }">
              <template v-if="row.status === 'PENDING'">
                <el-button link type="primary" @click="goCashier(row)">继续支付</el-button>
                <el-button
                  link
                  type="danger"
                  :loading="cancellingNo === row.orderNo"
                  @click="handleCancelOrder(row)"
                >
                  取消
                </el-button>
              </template>
              <span v-else class="muted">{{ row.paidAt ? `支付于 ${formatDateTime(row.paidAt)}` : '-' }}</span>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </StateWrapper>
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
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.quota-period {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.quota-progress {
  margin-bottom: var(--space-4);
}

.quota-desc {
  margin-bottom: var(--space-2);
}

.plan-list {
  margin: var(--space-4) 0 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.plan-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding-bottom: var(--space-2);
  border-bottom: 1px solid var(--color-border);
}

.plan-item:last-child {
  border-bottom: none;
  padding-bottom: 0;
}

.plan-info {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-2);
  min-width: 0;
}

.plan-list li {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.plan-list li:last-child {
  border-bottom: none;
  padding-bottom: 0;
}

.muted {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.plan-name {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.plan-meta {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-xs);
}

.plan-desc {
  flex: 1 1 100%;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
