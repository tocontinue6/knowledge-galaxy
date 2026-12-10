<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { createModelProfile, testModelProfile, updateModelProfile } from '@/api/modelProfile'
import { AGENT_FEATURES } from '@/config/features'
import { isApiError } from '@/request/error'
import type { ModelProfile, ModelProfileInput } from '@/types/modelProfile'

/**
 * 模型添加/编辑弹窗：对齐市场常见 Agent 的「自定义模型」表单。
 * 组件被模型切换面板与 AI 设置页共用，避免两处表单逻辑重复。
 */
interface Props {
  modelValue: boolean
  /** 为空表示新建 */
  profile?: ModelProfile | null
}

const props = withDefaults(defineProps<Props>(), { profile: null })
const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  saved: [profile: ModelProfile]
}>()

const API_FORMATS = [
  { value: 'openai-compatible', label: 'OpenAI Chat Completions 格式' },
  { value: 'bailian', label: '阿里云百炼（OpenAI 兼容）' },
  { value: 'mock', label: 'mock（离线模拟，不发起真实请求）' },
]

const saving = ref(false)
const testing = ref(false)
const fullUrl = ref(false)
const advancedOpen = ref<string[]>([])
const form = ref({
  name: '',
  provider: 'openai-compatible',
  baseUrl: '',
  modelName: '',
  apiKey: '',
  inputPricePer1k: 0,
  outputPricePer1k: 0,
  isDefault: false,
})

const isEdit = computed(() => props.profile !== null)
const isMock = computed(() => form.value.provider === 'mock')

const urlPlaceholder = computed(() =>
  fullUrl.value
    ? '例如：https://api.example.com/v1/chat/completions'
    : '例如：https://api.openai.com/v1',
)

const urlHint = computed(() =>
  fullUrl.value
    ? '已开启完整 URL：请填写到 /chat/completions，服务端将原样使用。'
    : '请填写服务端点地址（如 /v1），/chat/completions 会由系统自动补齐。',
)

function reset(): void {
  const profile = props.profile
  fullUrl.value = Boolean(profile?.baseUrl?.endsWith('/chat/completions'))
  advancedOpen.value = []
  form.value = {
    name: profile?.name ?? '',
    provider: profile?.provider ?? 'openai-compatible',
    baseUrl: profile?.baseUrl ?? '',
    modelName: profile?.modelName ?? '',
    apiKey: '',
    inputPricePer1k: profile?.inputPricePer1k ?? 0,
    outputPricePer1k: profile?.outputPricePer1k ?? 0,
    isDefault: profile?.isDefault ?? false,
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      reset()
    }
  },
)

/** mock 档案使用假地址，避免用户误填必填项 */
watch(
  () => form.value.provider,
  (provider) => {
    if (provider === 'mock') {
      fullUrl.value = false
    }
  },
)

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function validate(): boolean {
  if (!form.value.name.trim()) {
    ElMessage.warning('请填写模型展示名称')
    return false
  }
  if (!form.value.modelName.trim()) {
    ElMessage.warning('请填写模型 ID')
    return false
  }
  if (!isMock.value) {
    const baseUrl = form.value.baseUrl.trim()
    if (!baseUrl.startsWith('http://') && !baseUrl.startsWith('https://')) {
      ElMessage.warning('请填写 http(s) 开头的请求地址')
      return false
    }
    if (fullUrl.value && !baseUrl.replace(/\/+$/, '').endsWith('/chat/completions')) {
      ElMessage.warning('开启完整 URL 时，地址需要以 /chat/completions 结尾')
      return false
    }
    if (!isEdit.value && !form.value.apiKey.trim()) {
      ElMessage.warning('请填写 API 密钥')
      return false
    }
  }
  return true
}

function buildPayload(): ModelProfileInput {
  const apiKey = form.value.apiKey.trim()
  const payload: ModelProfileInput = {
    name: form.value.name.trim(),
    provider: form.value.provider,
    baseUrl: isMock.value ? '' : form.value.baseUrl.trim(),
    modelName: form.value.modelName.trim(),
    inputPricePer1k: form.value.inputPricePer1k ?? 0,
    outputPricePer1k: form.value.outputPricePer1k ?? 0,
    isDefault: form.value.isDefault,
  }
  if (apiKey) {
    payload.apiKey = apiKey
  }
  return payload
}

async function submit(): Promise<void> {
  if (!validate()) {
    return
  }
  saving.value = true
  try {
    const saved = isEdit.value
      ? await updateModelProfile(props.profile!.id, buildPayload())
      : await createModelProfile(buildPayload())
    ElMessage.success(isEdit.value ? '模型已更新' : '模型已添加，可直接在对话中切换使用')
    emit('saved', saved)
    emit('update:modelValue', false)
  } catch (error) {
    ElMessage.error(messageOf(error, '保存失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}

/** 编辑已有档案时可直接发起连通性测试，便于一次性配置后确认可用 */
async function testConnection(): Promise<void> {
  if (!props.profile) {
    return
  }
  testing.value = true
  try {
    const result = await testModelProfile(props.profile.id)
    ElMessage.success(`连通成功：${result.modelName}，${result.latencyMs}ms`)
  } catch (error) {
    ElMessage.error(messageOf(error, '连通性测试失败'))
  } finally {
    testing.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="isEdit ? '编辑模型' : '自定义模型'"
    width="560px"
    :close-on-click-modal="false"
    destroy-on-close
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-form :model="form" label-position="top" class="model-form">
      <el-form-item label="API 格式" required>
        <el-select v-model="form.provider" class="full">
          <el-option
            v-for="format in API_FORMATS"
            :key="format.value"
            :value="format.value"
            :label="format.label"
          />
        </el-select>
      </el-form-item>

      <template v-if="!isMock">
        <el-form-item>
          <template #label>
            <div class="label-row">
              <span>请求地址</span>
              <span class="url-switch">
                完整 URL
                <el-switch v-model="fullUrl" size="small" />
              </span>
            </div>
          </template>
          <el-input v-model="form.baseUrl" :placeholder="urlPlaceholder" />
          <p class="field-hint">{{ urlHint }}</p>
        </el-form-item>

        <el-form-item label="API 密钥" :required="!isEdit">
          <el-input
            v-model="form.apiKey"
            type="password"
            show-password
            :placeholder="isEdit ? '留空表示不修改已保存的密钥' : '请输入 API Key，仅加密存储'"
          />
        </el-form-item>
      </template>

      <div class="form-grid">
        <el-form-item label="模型 ID" required>
          <el-input v-model="form.modelName" maxlength="128" placeholder="例如：gpt-4o-mini" />
        </el-form-item>
        <el-form-item label="模型展示名称" required>
          <el-input
            v-model="form.name"
            maxlength="64"
            show-word-limit
            placeholder="列表中显示的别名"
          />
        </el-form-item>
      </div>

      <el-collapse v-model="advancedOpen" class="advanced">
        <el-collapse-item title="高级配置" name="advanced">
          <div class="form-grid">
            <el-form-item label="输入单价（微分/千 token）">
              <el-input-number v-model="form.inputPricePer1k" :min="0" :step="100" />
            </el-form-item>
            <el-form-item label="输出单价（微分/千 token）">
              <el-input-number v-model="form.outputPricePer1k" :min="0" :step="100" />
            </el-form-item>
          </div>
          <el-form-item label="设为默认模型">
            <el-switch v-model="form.isDefault" />
            <span class="field-hint inline">设为默认后，新会话优先使用该模型</span>
          </el-form-item>
        </el-collapse-item>
      </el-collapse>

      <p class="dialog-note">
        连通性测试会发起一次真实请求，可能消耗少量 Token；密钥只加密存储，任何接口都不回显。
      </p>
    </el-form>

    <template #footer>
      <div class="dialog-footer">
        <el-button v-if="isEdit" :loading="testing" @click="testConnection">连通性测试</el-button>
        <div class="footer-right">
          <el-button @click="emit('update:modelValue', false)">取消</el-button>
          <el-button
            type="primary"
            :data-feature="AGENT_FEATURES.modelAdd"
            :loading="saving"
            @click="submit"
          >
            {{ isEdit ? '保存修改' : '添加模型' }}
          </el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.model-form :deep(.el-form-item) {
  margin-bottom: var(--space-3);
}

.full {
  width: 100%;
}

.label-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
}

.url-switch {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.field-hint {
  margin: 6px 0 0;
  font-size: var(--font-size-xs);
  line-height: 1.5;
  color: var(--color-text-tertiary);
}

.field-hint.inline {
  margin-left: var(--space-2);
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-3);
}

.advanced {
  margin-bottom: var(--space-3);
}

.dialog-note {
  margin: 0;
  padding: var(--space-2) var(--space-3);
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-page);
  border-radius: var(--radius-sm);
}

.dialog-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.footer-right {
  display: flex;
  gap: var(--space-2);
}

@media (max-width: 520px) {
  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
