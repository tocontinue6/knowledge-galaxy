<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { exportFeedbackCsv, fetchModelCallOverview } from '@/api/observability'
import { isApiError } from '@/request/error'
import { AGENT_FEATURES } from '@/config/features'
import type { ModelCallOverview } from '@/types/observability'
import StateWrapper from '@/components/common/StateWrapper.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

function formatDate(date: Date): string {
  const year = date.getFullYear()
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${year}-${month}-${day}`
}

const today = new Date()
const start = new Date(today)
start.setDate(start.getDate() - 6)

const from = ref(formatDate(start))
const to = ref(formatDate(today))
const overview = ref<ModelCallOverview | null>(null)
const loading = ref(true)
const errorMessage = ref('')
const exporting = ref(false)

const ERROR_LABELS: Record<number, string> = {
  42212: '额度不足',
  42900: '触发限流',
  50001: '模型调用失败',
  50003: '智能体执行失败',
  40001: '参数校验失败',
  40300: '无权限',
}

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function load(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    overview.value = await fetchModelCallOverview(from.value, to.value)
  } catch (error) {
    overview.value = null
    errorMessage.value = messageOf(error, '模型调用看板加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

async function handleExportFeedback(): Promise<void> {
  exporting.value = true
  try {
    const buffer = await exportFeedbackCsv(from.value, to.value)
    const blob = new Blob([buffer], { type: 'text/csv;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = `answer-feedback-${from.value}-${to.value}.csv`
    anchor.click()
    URL.revokeObjectURL(url)
    ElMessage.success('反馈数据已导出')
  } catch (error) {
    ElMessage.error(messageOf(error, '导出失败，请稍后重试'))
  } finally {
    exporting.value = false
  }
}

function rateText(rate: number): string {
  return `${(rate * 100).toFixed(1)}%`
}

function errorLabel(code: number | null): string {
  if (code === null) {
    return '-'
  }
  return ERROR_LABELS[code] ? `${code} ${ERROR_LABELS[code]}` : String(code)
}

watch([from, to], () => {
  void load()
})

onMounted(() => {
  void load()
})
</script>

<template>
  <section class="observability-page" :data-feature="AGENT_FEATURES.modelObservability">
    <header class="page-header">
      <div>
        <h2 class="page-title">模型可观测性</h2>
        <p class="page-desc">
          查看模型调用成功率、P95 延迟、错误分布与按模型调用量；调用日志只记录输入长度与哈希，不保存提示词全文。
        </p>
      </div>
      <el-button size="small" :loading="exporting" @click="handleExportFeedback">导出反馈 CSV</el-button>
    </header>

    <div class="filter-bar">
      <el-date-picker
        v-model="from"
        type="date"
        size="small"
        value-format="YYYY-MM-DD"
        placeholder="开始日期"
        class="filter-date"
      />
      <el-date-picker
        v-model="to"
        type="date"
        size="small"
        value-format="YYYY-MM-DD"
        placeholder="结束日期"
        class="filter-date"
      />
      <el-button size="small" :loading="loading" @click="load">刷新</el-button>
    </div>

    <StateWrapper :loading="loading" :error="errorMessage" :empty="false" @retry="load">
      <template #loading>
        <LoadingSkeleton :rows="4" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="load" />
      </template>

      <div v-if="overview" class="kpi-grid">
        <div class="kpi-card">
          <span class="kpi-label">总调用</span>
          <strong class="kpi-value">{{ overview.totalCalls }}</strong>
        </div>
        <div class="kpi-card">
          <span class="kpi-label">成功率</span>
          <strong class="kpi-value">{{ rateText(overview.successRate) }}</strong>
        </div>
        <div class="kpi-card">
          <span class="kpi-label">P95 延迟</span>
          <strong class="kpi-value">{{ overview.p95LatencyMs }}ms</strong>
        </div>
        <div class="kpi-card">
          <span class="kpi-label">平均延迟</span>
          <strong class="kpi-value">{{ overview.avgLatencyMs }}ms</strong>
        </div>
      </div>

      <div v-if="overview" class="card-grid">
        <el-card shadow="never" class="observability-card">
          <template #header>按模型调用量</template>
          <el-table :data="overview.byModel" size="small" empty-text="暂无调用记录">
            <el-table-column label="模型" min-width="150" show-overflow-tooltip>
              <template #default="{ row }">{{ row.modelName || '平台默认模型' }}</template>
            </el-table-column>
            <el-table-column prop="provider" label="供应商" width="110" />
            <el-table-column prop="calls" label="调用" width="70" />
            <el-table-column label="成功率" width="90">
              <template #default="{ row }">{{ rateText(row.successRate) }}</template>
            </el-table-column>
            <el-table-column label="平均延迟" width="100">
              <template #default="{ row }">{{ row.avgLatencyMs }}ms</template>
            </el-table-column>
            <el-table-column label="tokens" width="110">
              <template #default="{ row }">{{ row.promptTokens + row.completionTokens }}</template>
            </el-table-column>
          </el-table>
        </el-card>

        <el-card shadow="never" class="observability-card">
          <template #header>错误 Top5</template>
          <el-table :data="overview.topErrors" size="small" empty-text="暂无错误">
            <el-table-column label="错误码" min-width="180">
              <template #default="{ row }">{{ errorLabel(row.errorCode) }}</template>
            </el-table-column>
            <el-table-column prop="calls" label="次数" width="80" />
          </el-table>
        </el-card>
      </div>

      <el-card v-if="overview" shadow="never" class="observability-card daily-card">
        <template #header>按天趋势</template>
        <el-table :data="overview.daily" size="small" empty-text="暂无调用记录">
          <el-table-column prop="date" label="日期" width="130" />
          <el-table-column prop="calls" label="调用" width="90" />
          <el-table-column label="成功率" width="110">
            <template #default="{ row }">{{ rateText(row.successRate) }}</template>
          </el-table-column>
          <el-table-column label="平均延迟" width="120">
            <template #default="{ row }">{{ row.avgLatencyMs }}ms</template>
          </el-table-column>
        </el-table>
      </el-card>
    </StateWrapper>
  </section>
</template>

<style scoped>
.observability-page {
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
  max-width: 780px;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.filter-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.filter-date {
  width: 150px;
}

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  gap: var(--space-3);
}

.kpi-card {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.kpi-label {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.kpi-value {
  font-size: var(--font-size-lg);
  color: var(--color-text-primary);
}

.card-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: var(--space-3);
}

.observability-card {
  border-radius: var(--radius-lg);
}

.daily-card {
  margin-top: var(--space-3);
}
</style>
