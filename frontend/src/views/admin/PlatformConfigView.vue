<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchPlatformConfig, updatePlatformConfig } from '@/api/config'
import { isApiError } from '@/request/error'
import { useSessionStore } from '@/stores/session'
import {
  CONFIG_KEYS,
  CONFIG_LIMITS,
  type PlatformConfigForm,
  type PlatformConfigUpdate,
} from '@/types/config'

const session = useSessionStore()
const isAdmin = computed(() => session.role === 'ADMIN')

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

/** 参数项渲染配置：标签、说明与取值区间集中声明，模板只负责展示 */
const items = [
  {
    key: 'maxPerMentor',
    configKey: CONFIG_KEYS.maxPerMentor,
    label: '导师小组上限',
    unit: '个',
    hint: '每位导师最多可同时创建的进行中小组数量',
    ...CONFIG_LIMITS.maxPerMentor,
  },
  {
    key: 'maxMembers',
    configKey: CONFIG_KEYS.maxMembers,
    label: '小组人数上限',
    unit: '人',
    hint: '单个科研小组可容纳的最大成员数，与小组自身上限取较小值',
    ...CONFIG_LIMITS.maxMembers,
  },
  {
    key: 'reviewDeadlineDays',
    configKey: CONFIG_KEYS.reviewDeadlineDays,
    label: '申请审核时限',
    unit: '天',
    hint: '导师处理加入申请的参考时限，用于前端提示',
    ...CONFIG_LIMITS.reviewDeadlineDays,
  },
  {
    key: 'freeTokensMonthly',
    configKey: CONFIG_KEYS.freeTokensMonthly,
    label: '每月免费 token 池',
    unit: 'tokens',
    hint: '平台模型每月免费 token 总量，0 表示不启用提示；用尽后仅提示，不阻断调用',
    ...CONFIG_LIMITS.freeTokensMonthly,
  },
] as const

const form = reactive<PlatformConfigForm>({
  maxPerMentor: CONFIG_LIMITS.maxPerMentor.fallback,
  maxMembers: CONFIG_LIMITS.maxMembers.fallback,
  reviewDeadlineDays: CONFIG_LIMITS.reviewDeadlineDays.fallback,
  freeTokensMonthly: CONFIG_LIMITS.freeTokensMonthly.fallback,
})

const loading = ref(false)
const saving = ref(false)
const errorMessage = ref('')

function toNumber(value: string | undefined, fallback: number): number {
  const parsed = Number.parseInt(value ?? '', 10)
  return Number.isFinite(parsed) ? parsed : fallback
}

function applyConfig(values: Record<string, string>): void {
  form.maxPerMentor = toNumber(values[CONFIG_KEYS.maxPerMentor], CONFIG_LIMITS.maxPerMentor.fallback)
  form.maxMembers = toNumber(values[CONFIG_KEYS.maxMembers], CONFIG_LIMITS.maxMembers.fallback)
  form.reviewDeadlineDays = toNumber(
    values[CONFIG_KEYS.reviewDeadlineDays],
    CONFIG_LIMITS.reviewDeadlineDays.fallback,
  )
  form.freeTokensMonthly = toNumber(
    values[CONFIG_KEYS.freeTokensMonthly],
    CONFIG_LIMITS.freeTokensMonthly.fallback,
  )
}

async function loadConfig(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    applyConfig(await fetchPlatformConfig())
  } catch (error) {
    errorMessage.value = messageOf(error, '平台参数加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function validate(): boolean {
  for (const item of items) {
    const value = form[item.key]
    if (!Number.isInteger(value)) {
      ElMessage.warning(`请填写「${item.label}」的整数值`)
      return false
    }
    if ((value ?? 0) < item.min || (value ?? 0) > item.max) {
      ElMessage.warning(`「${item.label}」需在 ${item.min}-${item.max} 之间`)
      return false
    }
  }
  return true
}

async function submit(): Promise<void> {
  if (!validate()) {
    return
  }
  const payload: PlatformConfigUpdate = {
    [CONFIG_KEYS.maxPerMentor]: form.maxPerMentor ?? CONFIG_LIMITS.maxPerMentor.fallback,
    [CONFIG_KEYS.maxMembers]: form.maxMembers ?? CONFIG_LIMITS.maxMembers.fallback,
    [CONFIG_KEYS.reviewDeadlineDays]:
      form.reviewDeadlineDays ?? CONFIG_LIMITS.reviewDeadlineDays.fallback,
    [CONFIG_KEYS.freeTokensMonthly]:
      form.freeTokensMonthly ?? CONFIG_LIMITS.freeTokensMonthly.fallback,
  }
  saving.value = true
  try {
    applyConfig(await updatePlatformConfig(payload))
    ElMessage.success('平台参数已保存')
  } catch (error) {
    ElMessage.error(messageOf(error, '平台参数保存失败'))
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  if (!isAdmin.value) {
    return
  }
  void loadConfig()
})
</script>

<template>
  <section class="platform-config">
    <header class="page-header">
      <div>
        <h2 class="page-title">平台参数配置</h2>
        <p class="page-desc">
          维护科研小组的规模与申请审核参数；保存后立即作用于新建小组、成员加入与申请审核，所有改动都会写入审计日志。
        </p>
      </div>
      <el-button type="primary" :disabled="!isAdmin" :loading="saving" @click="submit">保存</el-button>
    </header>

    <el-alert
      v-if="!isAdmin"
      title="仅管理员可访问"
      description="当前账号不是管理员，无法查看或修改平台参数，请联系系统管理员。"
      type="warning"
      :closable="false"
      show-icon
    />

    <el-card v-else shadow="never" class="config-card">
      <template #header>
        <div class="card-header">
          <span>小组与申请参数</span>
          <el-button size="small" :loading="loading" @click="loadConfig">重新读取</el-button>
        </div>
      </template>

      <el-alert v-if="errorMessage" :title="errorMessage" type="error" :closable="false" show-icon />

      <el-form v-else v-loading="loading" label-width="120px" label-position="left" class="config-form">
        <el-form-item v-for="item in items" :key="item.configKey" :label="item.label">
          <div class="field-block">
            <div class="field">
              <el-input-number
                v-model="form[item.key]"
                :min="item.min"
                :max="item.max"
                :step="1"
                :precision="0"
                class="field-control"
              />
              <span class="field-unit">{{ item.unit }}</span>
            </div>
            <p class="field-hint">
              {{ item.hint }}（范围 {{ item.min }}-{{ item.max }}，参数键 {{ item.configKey }}）
            </p>
          </div>
        </el-form-item>
      </el-form>
    </el-card>
  </section>
</template>

<style scoped>
.platform-config {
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

.config-card {
  border-radius: var(--radius-lg);
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.config-form {
  max-width: 640px;
}

.field-block {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  width: 100%;
}

.field {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.field-control {
  width: 180px;
}

.field-unit {
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.field-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}
</style>
