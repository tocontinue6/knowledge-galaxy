<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { cancelPaymentOrder, fetchPaymentOrder, payPaymentOrder } from '@/api/payment'
import { isApiError } from '@/request/error'
import type { PaymentOrder } from '@/types/payment'
import { PAYMENT_METHOD_LABELS, PAYMENT_STATUS_LABELS } from '@/types/payment'
import { formatDateTime } from '@/utils/format'
import NavIcon from '@/components/layout/NavIcon.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StateWrapper from '@/components/common/StateWrapper.vue'

const route = useRoute()
const router = useRouter()

const orderNo = computed(() => String(route.params.orderNo ?? ''))
const order = ref<PaymentOrder | null>(null)
const loading = ref(true)
const errorMessage = ref('')
const paying = ref(false)
const cancelling = ref(false)
const refreshing = ref(false)

const paid = computed(() => order.value?.status === 'PAID')
const cancelled = computed(() => order.value?.status === 'CANCELLED')
const pending = computed(() => order.value?.status === 'PENDING')
const isAlipay = computed(() => order.value?.paymentMethod === 'ALIPAY')

let pollTimer = 0

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadOrder(showError = true): Promise<void> {
  if (!orderNo.value) {
    loading.value = false
    errorMessage.value = '订单号无效'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    order.value = await fetchPaymentOrder(orderNo.value)
    managePolling()
  } catch (error) {
    order.value = null
    if (showError) {
      errorMessage.value = messageOf(error, '订单加载失败，请稍后重试')
    }
  } finally {
    loading.value = false
  }
}

/** 支付宝采用异步通知，待支付时轮询订单状态，支付完成后自动停止 */
function managePolling(): void {
  stopPolling()
  if (isAlipay.value && pending.value) {
    pollTimer = window.setInterval(() => {
      void refreshSilently()
    }, 5000)
  }
}

async function refreshSilently(): Promise<void> {
  if (!pending.value) {
    stopPolling()
    return
  }
  try {
    const latest = await fetchPaymentOrder(orderNo.value)
    order.value = latest
    if (!pending.value) {
      stopPolling()
      if (latest.status === 'PAID') {
        ElMessage.success('支付成功，套餐已开通')
      }
    }
  } catch {
    // 轮询失败静默处理，用户可手动刷新
  }
}

function stopPolling(): void {
  if (pollTimer) {
    window.clearInterval(pollTimer)
    pollTimer = 0
  }
}

async function handleRefresh(): Promise<void> {
  if (refreshing.value) {
    return
  }
  refreshing.value = true
  try {
    await loadOrder()
    if (pending.value) {
      ElMessage.info('暂未收到支付结果，请完成支付后稍候再试')
    }
  } finally {
    refreshing.value = false
  }
}

function openAlipay(): void {
  if (!order.value?.cashierUrl) {
    ElMessage.warning('缺少支付宝收银台地址')
    return
  }
  window.open(order.value.cashierUrl, '_blank', 'noopener')
}

async function handlePay(): Promise<void> {
  if (!order.value || paying.value) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认支付 ￥${order.value.amount}，开通「${order.value.planName}」？本环境为沙箱收银台，不会产生真实扣款。`,
      '确认支付',
      { type: 'warning', confirmButtonText: '确认支付', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  paying.value = true
  try {
    order.value = await payPaymentOrder(order.value.orderNo)
    ElMessage.success('支付成功，套餐已开通')
  } catch (error) {
    ElMessage.error(messageOf(error, '支付失败，请稍后重试'))
  } finally {
    paying.value = false
  }
}

async function handleCancel(): Promise<void> {
  if (!order.value || cancelling.value) {
    return
  }
  try {
    await ElMessageBox.confirm('取消后订单不可继续支付，确认取消？', '取消订单', {
      type: 'warning',
      confirmButtonText: '取消订单',
      cancelButtonText: '返回',
    })
  } catch {
    return
  }
  cancelling.value = true
  try {
    order.value = await cancelPaymentOrder(order.value.orderNo)
    stopPolling()
    ElMessage.success('订单已取消')
  } catch (error) {
    ElMessage.error(messageOf(error, '取消失败，请稍后重试'))
  } finally {
    cancelling.value = false
  }
}

function goQuota(): void {
  void router.push({ name: 'settings-quota' })
}

onMounted(() => loadOrder())
onBeforeUnmount(stopPolling)
</script>

<template>
  <section class="cashier-page">
    <header class="page-header">
      <div class="header-main">
        <el-button link class="back-button" @click="goQuota">
          <NavIcon name="arrow" :size="16" />
          返回 AI 额度
        </el-button>
        <h2 class="page-title">套餐收银台</h2>
        <p class="page-desc">
          支持沙箱网关与支付宝网页支付。沙箱确认后立即开通、不产生真实扣款；支付宝支付结果以异步通知为准，页面会自动刷新状态。
        </p>
      </div>
    </header>

    <StateWrapper :loading="loading" :error="errorMessage" :empty="false" @retry="loadOrder">
      <template #loading>
        <LoadingSkeleton :rows="4" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadOrder" />
      </template>

      <el-card v-if="order" shadow="never" class="cashier-card">
        <template #header>
          <div class="card-header">
            <span>订单信息</span>
            <el-tag size="small" :type="paid ? 'success' : cancelled ? 'info' : 'warning'">
              {{ PAYMENT_STATUS_LABELS[order.status] }}
            </el-tag>
          </div>
        </template>

        <el-descriptions :column="2" border>
          <el-descriptions-item label="订单号">{{ order.orderNo }}</el-descriptions-item>
          <el-descriptions-item label="套餐">{{ order.planName }}</el-descriptions-item>
          <el-descriptions-item label="应付金额">￥{{ order.amount }}</el-descriptions-item>
          <el-descriptions-item label="支付方式">
            {{ PAYMENT_METHOD_LABELS[order.paymentMethod] ?? order.paymentMethod }}
          </el-descriptions-item>
          <el-descriptions-item label="创建时间">
            {{ formatDateTime(order.createdAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="支付时间">
            {{ order.paidAt ? formatDateTime(order.paidAt) : '未支付' }}
          </el-descriptions-item>
          <el-descriptions-item label="支付流水" :span="2">
            {{ order.transactionId || '-' }}
          </el-descriptions-item>
        </el-descriptions>

        <el-alert
          v-if="paid"
          class="status-alert"
          title="支付成功，套餐已开通"
          type="success"
          :closable="false"
          show-icon
        />
        <el-alert
          v-else-if="cancelled"
          class="status-alert"
          title="订单已取消，如需购买请重新下单"
          type="info"
          :closable="false"
          show-icon
        />
        <el-alert
          v-else-if="pending && isAlipay"
          class="status-alert"
          title="请在支付宝完成支付"
          description="支付完成后通常几秒内自动开通；若状态未更新，可点击下方「刷新支付状态」。"
          type="info"
          :closable="false"
          show-icon
        />

        <div class="actions">
          <template v-if="pending">
            <el-button v-if="isAlipay" type="primary" @click="openAlipay">
              打开支付宝收银台
            </el-button>
            <el-button v-if="isAlipay" :loading="refreshing" @click="handleRefresh">
              刷新支付状态
            </el-button>
            <el-button v-else type="primary" :loading="paying" @click="handlePay">模拟支付</el-button>
            <el-button :loading="cancelling" @click="handleCancel">取消订单</el-button>
          </template>
          <el-button v-else @click="goQuota">返回 AI 额度</el-button>
        </div>
      </el-card>
    </StateWrapper>
  </section>
</template>

<style scoped>
.cashier-page {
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
  max-width: 760px;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.cashier-card {
  max-width: 760px;
  border-radius: var(--radius-lg);
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.status-alert {
  margin-top: var(--space-4);
}

.actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
  margin-top: var(--space-4);
}
</style>
