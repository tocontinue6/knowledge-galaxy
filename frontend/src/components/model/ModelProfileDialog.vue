<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createModelProfile,
  draftTestModelProfile,
  fetchAvailableModels,
  setDefaultModelProfile,
  testModelProfile,
  updateModelProfile,
} from '@/api/modelProfile'
import { useModelStore } from '@/stores/model'
import { AGENT_FEATURES } from '@/config/features'
import { isApiError } from '@/request/error'
import type {
  ModelProfile,
  ModelProfileDraftTestResult,
  ModelProfileInput,
} from '@/types/modelProfile'

/**
 * 模型添加/编辑弹窗：对齐市场常见 Agent 的「自定义模型」表单。
 * 供应商模板、模型列表拉取、保存前连通性测试与能力字段都在这里闭环，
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

interface ProviderTemplate {
  value: string
  label: string
  provider: string
  baseUrl: string
  defaultModel: string
  recommendedMaxTokens: number
  note: string
}

const API_FORMATS = [
  { value: 'openai-compatible', label: 'OpenAI Chat Completions 格式' },
  { value: 'bailian', label: '阿里云百炼（OpenAI 兼容）' },
  { value: 'mock', label: 'mock（离线模拟，不发起真实请求）' },
]

/** 供应商模板：一键填充地址、默认模型与推荐输出上限 */
const PROVIDER_TEMPLATES: ProviderTemplate[] = [
  {
    value: 'openai',
    label: 'OpenAI',
    provider: 'openai-compatible',
    baseUrl: 'https://api.openai.com/v1',
    defaultModel: 'gpt-4o-mini',
    recommendedMaxTokens: 4096,
    note: '标准 OpenAI 端点；如需组织/项目标识，按供应商文档在地址或网关上配置。',
  },
  {
    value: 'deepseek',
    label: 'DeepSeek',
    provider: 'openai-compatible',
    baseUrl: 'https://api.deepseek.com/v1',
    defaultModel: 'deepseek-chat',
    recommendedMaxTokens: 8192,
    note: 'DeepSeek 不提供 Embedding 接口；向量来源请选择百炼等其他供应商。',
  },
  {
    value: 'bailian',
    label: '阿里云百炼',
    provider: 'bailian',
    baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    defaultModel: 'qwen-plus',
    recommendedMaxTokens: 8192,
    note: '按地域选择端点（北京/新加坡）；同时支持 text-embedding-v4 向量模型。',
  },
  {
    value: 'zhipu',
    label: '智谱 AI',
    provider: 'openai-compatible',
    baseUrl: 'https://open.bigmodel.cn/api/paas/v4',
    defaultModel: 'glm-4-flash',
    recommendedMaxTokens: 4096,
    note: '使用智谱开放平台的 API Key，模型 ID 形如 glm-4-flash。',
  },
  {
    value: 'moonshot',
    label: 'Moonshot',
    provider: 'openai-compatible',
    baseUrl: 'https://api.moonshot.cn/v1',
    defaultModel: 'moonshot-v1-8k',
    recommendedMaxTokens: 4096,
    note: '长上下文模型请按模型 ID 中的窗口规格选择。',
  },
  {
    value: 'openrouter',
    label: 'OpenRouter',
    provider: 'openai-compatible',
    baseUrl: 'https://openrouter.ai/api/v1',
    defaultModel: 'openai/gpt-4o-mini',
    recommendedMaxTokens: 4096,
    note: '支持多供应商路由；模型 ID 形如 vendor/model。',
  },
  {
    value: 'custom',
    label: '自定义',
    provider: 'openai-compatible',
    baseUrl: '',
    defaultModel: '',
    recommendedMaxTokens: 4096,
    note: '填写任意 OpenAI 兼容端点；完整 URL 请直接填到 /chat/completions。',
  },
]

const CAPABILITY_OPTIONS = [
  { value: 'reasoning', label: '推理' },
  { value: 'vision', label: '视觉' },
  { value: 'tool', label: '工具调用' },
  { value: 'long-context', label: '长上下文' },
]

const SAVE_GATE_KEY = 'researchos.model.saveRequiresTest'

const modelStore = useModelStore()
const saving = ref(false)
const testing = ref(false)
const draftTesting = ref(false)
const loadingModels = ref(false)
const fullUrl = ref(false)
const advancedOpen = ref<string[]>([])
const templateKey = ref('custom')
const availableModels = ref<string[]>([])
const modelsMessage = ref('')
const draftResult = ref<ModelProfileDraftTestResult | null>(null)
const draftTestPassed = ref(false)
const saveRequiresTest = ref(readSaveGate())
let suppressInvalidate = false

const form = ref({
  name: '',
  provider: 'openai-compatible',
  baseUrl: '',
  modelName: '',
  apiKey: '',
  contextLength: undefined as number | undefined,
  maxTokens: undefined as number | undefined,
  capabilityTags: [] as string[],
  inputPricePer1k: 0,
  outputPricePer1k: 0,
  isDefault: false,
  // 向量来源：仅支持 OpenAI 兼容 /embeddings 端点的供应商
  useForEmbedding: false,
  embeddingModelName: '',
  embeddingDim: 1024,
})

const isEdit = computed(() => props.profile !== null)
const isMock = computed(() => form.value.provider === 'mock')
const currentTemplate = computed(
  () => PROVIDER_TEMPLATES.find((item) => item.value === templateKey.value) ?? null,
)
const templateNote = computed(() => currentTemplate.value?.note ?? '')
const modelPlaceholder = computed(
  () => currentTemplate.value?.defaultModel || '例如：gpt-4o-mini',
)
const saveDisabled = computed(
  () => saving.value || (saveRequiresTest.value && !draftTestPassed.value),
)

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

function readSaveGate(): boolean {
  try {
    return localStorage.getItem(SAVE_GATE_KEY) !== 'false'
  } catch {
    return true
  }
}

function persistSaveGate(value: boolean): void {
  try {
    localStorage.setItem(SAVE_GATE_KEY, String(value))
  } catch {
    // 本地存储不可用时仅影响下次默认值，不阻断保存流程
  }
}

function detectTemplate(profile: ModelProfile | null): string {
  if (!profile || profile.provider === 'mock') {
    return 'custom'
  }
  const baseUrl = (profile.baseUrl || '').toLowerCase()
  const matched = PROVIDER_TEMPLATES.find(
    (item) => item.baseUrl && baseUrl.startsWith(item.baseUrl.toLowerCase()),
  )
  return matched?.value ?? 'custom'
}

function reset(): void {
  const profile = props.profile
  suppressInvalidate = true
  fullUrl.value = Boolean(profile?.baseUrl?.endsWith('/chat/completions'))
  advancedOpen.value = profile?.useForEmbedding
    || profile?.contextLength
    || profile?.maxTokens
    || (profile?.capabilityTags?.length ?? 0) > 0
    ? ['advanced']
    : []
  templateKey.value = detectTemplate(profile)
  form.value = {
    name: profile?.name ?? '',
    provider: profile?.provider ?? 'openai-compatible',
    baseUrl: profile?.baseUrl ?? '',
    modelName: profile?.modelName ?? '',
    apiKey: '',
    contextLength: profile?.contextLength ?? undefined,
    maxTokens: profile?.maxTokens ?? undefined,
    capabilityTags: profile?.capabilityTags
      ? profile.capabilityTags.split(',').map((tag) => tag.trim()).filter(Boolean)
      : [],
    inputPricePer1k: profile?.inputPricePer1k ?? 0,
    outputPricePer1k: profile?.outputPricePer1k ?? 0,
    isDefault: profile?.isDefault ?? false,
    useForEmbedding: profile?.useForEmbedding ?? false,
    embeddingModelName: profile?.embeddingModelName ?? '',
    embeddingDim: profile?.embeddingDim ?? 1024,
  }
  availableModels.value = []
  modelsMessage.value = ''
  draftResult.value = null
  // 编辑已有档案默认已保存过，允许直接修改名称/价格；新建需测试或关闭保存门禁
  draftTestPassed.value = Boolean(profile) || form.value.provider === 'mock'
  nextTick(() => {
    suppressInvalidate = false
  })
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      reset()
      void modelStore.ensureLoaded()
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

/** 影响连通性的字段变化后，之前的测试结果不再可信 */
watch(
  () => [
    form.value.provider,
    form.value.baseUrl,
    form.value.modelName,
    form.value.apiKey,
    form.value.maxTokens,
  ],
  () => {
    if (suppressInvalidate) {
      return
    }
    draftResult.value = null
    draftTestPassed.value = form.value.provider === 'mock'
  },
)

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function applyTemplate(key: string): void {
  const template = PROVIDER_TEMPLATES.find((item) => item.value === key)
  if (!template) {
    return
  }
  templateKey.value = key
  form.value.provider = template.provider
  form.value.baseUrl = template.baseUrl
  if (template.defaultModel) {
    form.value.modelName = template.defaultModel
  }
  form.value.maxTokens = template.recommendedMaxTokens
  fullUrl.value = false
  availableModels.value = []
  modelsMessage.value = ''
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
  if (form.value.contextLength != null
    && (form.value.contextLength < 1 || form.value.contextLength > 10_000_000)) {
    ElMessage.warning('上下文长度需在 1-10000000 之间')
    return false
  }
  if (form.value.maxTokens != null
    && (form.value.maxTokens < 1 || form.value.maxTokens > 1_000_000)) {
    ElMessage.warning('输出上限需在 1-1000000 之间')
    return false
  }
  if (form.value.useForEmbedding) {
    if (!form.value.embeddingModelName.trim()) {
      ElMessage.warning('用作向量来源时必须填写向量模型名')
      return false
    }
    const dim = form.value.embeddingDim
    if (!dim || dim < 1 || dim > 4096) {
      ElMessage.warning('向量维度必须在 1-4096 之间')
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
    contextLength: form.value.contextLength || undefined,
    maxTokens: form.value.maxTokens || undefined,
    capabilityTags: form.value.capabilityTags.join(',') || undefined,
    inputPricePer1k: form.value.inputPricePer1k ?? 0,
    outputPricePer1k: form.value.outputPricePer1k ?? 0,
    isDefault: form.value.isDefault,
    useForEmbedding: form.value.useForEmbedding,
    embeddingModelName: form.value.useForEmbedding ? form.value.embeddingModelName.trim() : '',
    embeddingDim: form.value.useForEmbedding ? form.value.embeddingDim : undefined,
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
  if (saveRequiresTest.value && !draftTestPassed.value) {
    ElMessage.warning('请先点击「测试连通性」，或关闭「测试通过才允许保存」')
    return
  }
  // 第一个真实模型：保存后验证连通性，通过则引导设为账号默认
  const wasFirstReal = modelStore.loaded && modelStore.realProfiles.length === 0
  saving.value = true
  try {
    const saved = isEdit.value
      ? await updateModelProfile(props.profile!.id, buildPayload())
      : await createModelProfile(buildPayload())
    ElMessage.success(isEdit.value ? '模型已更新' : '模型已添加，可直接在对话中切换使用')
    emit('saved', saved)
    emit('update:modelValue', false)
    if (!isEdit.value && wasFirstReal && !saved.platform
      && saved.provider !== 'mock' && !saved.isDefault) {
      void guideFirstRealModel(saved)
    }
  } catch (error) {
    ElMessage.error(messageOf(error, '保存失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}

/** 保存前连通性测试：结果行内展示，失败给出可读原因与排查建议 */
async function runDraftTest(): Promise<void> {
  if (!form.value.modelName.trim()) {
    ElMessage.warning('请先填写模型 ID')
    return
  }
  if (!isMock.value && !form.value.baseUrl.trim()) {
    ElMessage.warning('请先填写请求地址')
    return
  }
  if (!isMock.value && !isEdit.value && !form.value.apiKey.trim()) {
    ElMessage.warning('请先填写 API 密钥')
    return
  }
  draftTesting.value = true
  draftResult.value = null
  try {
    draftResult.value = await draftTestModelProfile({
      provider: form.value.provider,
      baseUrl: isMock.value ? '' : form.value.baseUrl.trim(),
      modelName: form.value.modelName.trim(),
      apiKey: form.value.apiKey.trim() || undefined,
      profileId: isEdit.value ? props.profile!.id : undefined,
      maxTokens: form.value.maxTokens || undefined,
    })
    draftTestPassed.value = draftResult.value.success
    if (draftResult.value.success) {
      ElMessage.success('连通性测试通过')
    } else {
      ElMessage.warning('连通性测试未通过，请查看下方建议')
    }
  } catch (error) {
    draftResult.value = {
      success: false,
      latencyMs: 0,
      modelName: form.value.modelName,
      reply: null,
      httpStatus: null,
      errorSummary: messageOf(error, '连通性测试失败'),
      suggestions: ['检查网络后重试'],
    }
    draftTestPassed.value = false
    ElMessage.warning('连通性测试失败')
  } finally {
    draftTesting.value = false
  }
}

/** 拉取供应商模型列表：失败只提示原因，仍可继续手填模型 ID */
async function loadModels(): Promise<void> {
  if (!form.value.baseUrl.trim()) {
    modelsMessage.value = '请先填写请求地址'
    return
  }
  if (!isEdit.value && !form.value.apiKey.trim()) {
    modelsMessage.value = '请先填写 API 密钥'
    return
  }
  loadingModels.value = true
  modelsMessage.value = ''
  try {
    const result = await fetchAvailableModels({
      baseUrl: form.value.baseUrl.trim(),
      apiKey: form.value.apiKey.trim() || undefined,
      profileId: isEdit.value ? props.profile!.id : undefined,
    })
    availableModels.value = result.models
    modelsMessage.value = result.message
    if (result.models.length > 0) {
      ElMessage.success(result.message || '模型列表已拉取')
    } else {
      ElMessage.warning(result.message || '未拉取到模型，请继续手填')
    }
  } catch (error) {
    availableModels.value = []
    modelsMessage.value = messageOf(error, '拉取模型列表失败，请继续手填模型 ID')
    ElMessage.warning(modelsMessage.value)
  } finally {
    loadingModels.value = false
  }
}

function toggleSaveGate(value: string | number | boolean): void {
  saveRequiresTest.value = Boolean(value)
  persistSaveGate(saveRequiresTest.value)
}

/**
 * 首次配置真实模型：先验证连通性，通过后询问是否设为账号默认并用于所有新会话；
 * 用户取消或测试失败都不影响档案本身。
 */
async function guideFirstRealModel(profile: ModelProfile): Promise<void> {
  ElMessage.info('正在验证模型连通性…')
  try {
    const result = await testModelProfile(profile.id)
    if (result.demoModeDisabled) {
      await modelStore.loadPreference()
      ElMessage.success('连通性通过，已自动切换为真实调用')
    }
  } catch (error) {
    ElMessage.warning(messageOf(error, '连通性测试未通过，可稍后在 AI 设置页重试'))
    return
  }
  try {
    await ElMessageBox.confirm(
      '这是你的第一个真实模型，是否设为账号默认并立即用于所有新会话？',
      '设为默认模型',
      { confirmButtonText: '设为默认', cancelButtonText: '暂不设置', type: 'success' },
    )
  } catch {
    return
  }
  try {
    await setDefaultModelProfile(profile.id)
    await modelStore.refresh()
    ElMessage.success('已设为账号默认模型，新会话将自动使用')
  } catch (error) {
    ElMessage.error(messageOf(error, '默认模型设置失败，请稍后重试'))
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
    if (result.demoModeDisabled) {
      await modelStore.loadPreference()
      ElMessage.success(
        `连通成功：${result.modelName}，${result.latencyMs}ms；已自动切换为真实调用`,
      )
    } else {
      ElMessage.success(`连通成功：${result.modelName}，${result.latencyMs}ms`)
    }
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
    width="600px"
    :close-on-click-modal="false"
    destroy-on-close
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-form :model="form" label-position="top" class="model-form">
      <div class="form-grid">
        <el-form-item label="供应商模板">
          <el-select
            v-model="templateKey"
            class="full"
            :data-feature="AGENT_FEATURES.modelTemplate"
            @change="applyTemplate"
          >
            <el-option
              v-for="item in PROVIDER_TEMPLATES"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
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
      </div>
      <p v-if="templateNote" class="template-note">{{ templateNote }}</p>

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

      <el-form-item>
        <template #label>
          <div class="label-row">
            <span>模型 ID</span>
            <el-button
              link
              type="primary"
              size="small"
              :loading="loadingModels"
              :data-feature="AGENT_FEATURES.modelProbe"
              @click="loadModels"
            >
              拉取列表
            </el-button>
          </div>
        </template>
        <el-select
          v-model="form.modelName"
          class="full"
          filterable
          allow-create
          default-first-option
          clearable
          :loading="loadingModels"
          :placeholder="modelPlaceholder"
        >
          <el-option
            v-for="model in availableModels"
            :key="model"
            :value="model"
            :label="model"
          />
        </el-select>
        <p v-if="modelsMessage" class="field-hint">{{ modelsMessage }}</p>
      </el-form-item>

      <el-form-item label="模型展示名称" required>
        <el-input
          v-model="form.name"
          maxlength="64"
          show-word-limit
          placeholder="列表中显示的别名"
        />
      </el-form-item>

      <el-collapse v-model="advancedOpen" class="advanced">
        <el-collapse-item title="能力与高级配置" name="advanced">
          <div class="form-grid">
            <el-form-item label="上下文长度（tokens）">
              <el-input-number
                v-model="form.contextLength"
                :min="1"
                :max="10000000"
                :controls="false"
                placeholder="例如：128000"
              />
            </el-form-item>
            <el-form-item label="单次输出上限（tokens）">
              <el-input-number
                v-model="form.maxTokens"
                :min="1"
                :max="1000000"
                :controls="false"
                placeholder="例如：4096"
              />
            </el-form-item>
          </div>
          <el-form-item label="能力标签">
            <el-checkbox-group v-model="form.capabilityTags">
              <el-checkbox
                v-for="item in CAPABILITY_OPTIONS"
                :key="item.value"
                :value="item.value"
              >
                {{ item.label }}
              </el-checkbox>
            </el-checkbox-group>
          </el-form-item>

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

          <el-divider content-position="left">向量来源</el-divider>
          <el-form-item label="同时用作检索向量">
            <el-switch v-model="form.useForEmbedding" />
            <span class="field-hint inline">
              仅支持 OpenAI 兼容 /embeddings 端点（如百炼 text-embedding-v4），每个账号仅一条生效
            </span>
          </el-form-item>
          <template v-if="form.useForEmbedding">
            <div class="form-grid">
              <el-form-item label="向量模型名" required>
                <el-input
                  v-model="form.embeddingModelName"
                  maxlength="128"
                  placeholder="例如：text-embedding-v4"
                />
              </el-form-item>
              <el-form-item label="向量维度" required>
                <el-input-number v-model="form.embeddingDim" :min="1" :max="4096" />
              </el-form-item>
            </div>
            <p class="field-hint">
              切换向量来源后，已有文献的分块向量需重建，否则查询向量与库内向量不同源，检索相似度不可比。
            </p>
          </template>
        </el-collapse-item>
      </el-collapse>

      <div
        v-if="draftResult"
        class="probe-card"
        :class="draftResult.success ? 'is-success' : 'is-error'"
        :data-feature="AGENT_FEATURES.modelProbe"
      >
        <div class="probe-head">
          <span>{{ draftResult.success ? '连通成功' : '连通失败' }}</span>
          <span v-if="draftResult.success" class="probe-meta">
            {{ draftResult.modelName }} · {{ draftResult.latencyMs }}ms
          </span>
          <span v-else-if="draftResult.httpStatus" class="probe-meta">
            HTTP {{ draftResult.httpStatus }}
          </span>
        </div>
        <p v-if="draftResult.success && draftResult.reply" class="probe-text">
          {{ draftResult.reply }}
        </p>
        <p v-if="!draftResult.success && draftResult.errorSummary" class="probe-text">
          {{ draftResult.errorSummary }}
        </p>
        <p v-if="draftResult.success" class="probe-text">测试通过，可以保存该档案。</p>
        <ul v-if="draftResult.suggestions.length" class="probe-suggestions">
          <li v-for="item in draftResult.suggestions" :key="item">{{ item }}</li>
        </ul>
      </div>

      <div class="save-gate">
        <span class="gate-label">测试通过才允许保存</span>
        <el-switch :model-value="saveRequiresTest" size="small" @update:model-value="toggleSaveGate" />
        <span v-if="saveRequiresTest && !draftTestPassed" class="gate-hint">
          请先点击「测试连通性」
        </span>
      </div>

      <p class="dialog-note">
        密钥仅加密存储、任何接口都不回显；测试与拉取列表会真实请求供应商，可能消耗少量 Token。
      </p>
    </el-form>

    <template #footer>
      <div class="dialog-footer">
        <div class="footer-left">
          <el-button :loading="draftTesting" @click="runDraftTest">测试连通性</el-button>
          <el-button v-if="isEdit" :loading="testing" @click="testConnection">测试已存档案</el-button>
        </div>
        <div class="footer-right">
          <el-button @click="emit('update:modelValue', false)">取消</el-button>
          <el-button
            type="primary"
            :data-feature="AGENT_FEATURES.modelAdd"
            :loading="saving"
            :disabled="saveDisabled"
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

.template-note {
  margin: -4px 0 var(--space-3);
  padding: var(--space-2);
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-page);
  border-radius: var(--radius-sm);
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

.probe-card {
  margin-bottom: var(--space-3);
  padding: var(--space-3);
  font-size: var(--font-size-xs);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.probe-card.is-success {
  background-color: color-mix(in srgb, var(--color-success, #14866d) 8%, transparent);
  border-color: var(--color-success, #14866d);
}

.probe-card.is-error {
  background-color: color-mix(in srgb, var(--color-danger, #c03639) 8%, transparent);
  border-color: var(--color-danger, #c03639);
}

.probe-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
  color: var(--color-text-secondary);
}

.probe-meta {
  font-weight: 400;
  color: var(--color-text-tertiary);
}

.probe-text {
  margin: 6px 0 0;
  line-height: 1.6;
  color: var(--color-text-secondary);
  word-break: break-word;
}

.probe-suggestions {
  margin: 6px 0 0;
  padding-left: var(--space-4);
  line-height: 1.7;
  color: var(--color-text-tertiary);
}

.save-gate {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-page);
  border-radius: var(--radius-sm);
}

.gate-label {
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.gate-hint {
  font-size: var(--font-size-xs);
  color: var(--color-warning, #b88230);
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
  gap: var(--space-3);
}

.footer-left,
.footer-right {
  display: flex;
  gap: var(--space-2);
}

@media (max-width: 520px) {
  .form-grid {
    grid-template-columns: 1fr;
  }

  .dialog-footer {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
