<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { storeToRefs } from 'pinia'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchModelSettings } from '@/api/settings'
import {
  deleteModelProfile,
  demoModelProfile,
  duplicateModelProfile,
  fetchModelProfileExport,
  importModelProfiles,
  rebuildModelVectors,
  setDefaultModelProfile,
  testModelProfile,
  updateModelProfileStatus,
} from '@/api/modelProfile'
import { isApiError } from '@/request/error'
import { useModelStore } from '@/stores/model'
import { AGENT_FEATURES } from '@/config/features'
import type { ModelSettings } from '@/types/settings'
import type {
  ModelProfile,
  ModelProfileDemoResult,
  ModelProfileImportResult,
} from '@/types/modelProfile'
import StateWrapper from '@/components/common/StateWrapper.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import SettingsNav from '@/components/settings/SettingsNav.vue'
import ModelProfileDialog from '@/components/model/ModelProfileDialog.vue'
import MemorySection from '@/components/memory/MemorySection.vue'

interface BatchTestRow {
  id: number
  name: string
  success: boolean
  latencyMs: number
  message: string
  demoModeDisabled: boolean
}

const loading = ref(true)
const errorMessage = ref('')
const model = ref<ModelSettings | null>(null)

/** 模型档案统一由 Pinia store 维护，与对话页共享同一份状态 */
const modelStore = useModelStore()
const {
  profiles,
  loading: profilesLoading,
  demoMode,
  fallbackEnabled,
  defaultDemoMode,
  platformAllowed,
} = storeToRefs(modelStore)
const demoModeSaving = ref(false)
const fallbackSaving = ref(false)
/** 模型添加/编辑弹窗与对话页共用同一组件，避免两套表单逻辑 */
const dialogVisible = ref(false)
const editingProfile = ref<ModelProfile | null>(null)
const testingId = ref<number | null>(null)
/** 向量重建中的档案编号，避免重复投递 */
const rebuildingId = ref<number | null>(null)

/** 调用演示：选一条自有档案，由服务端用加密存储的 Key 真实调用一次 */
const demoProfileId = ref<number | null>(null)
const demoPrompt = ref('')
const demoRunning = ref(false)
const demoResult = ref<ModelProfileDemoResult | null>(null)
const demoError = ref('')
const codeTab = ref<'direct' | 'agent'>('direct')

/** 管理表格：筛选、排序、批量与导入导出 */
const selectedRows = ref<ModelProfile[]>([])
const filterProvider = ref('')
const filterStatus = ref<'' | 'ACTIVE' | 'DISABLED'>('')
const filterDefault = ref<'all' | 'default' | 'normal'>('all')
const onlyVector = ref(false)
const sortBy = ref<'recent' | 'name' | 'created'>('recent')
const statusUpdatingId = ref<number | null>(null)
const duplicatingId = ref<number | null>(null)
const batchTesting = ref(false)
const batchResult = ref<BatchTestRow[]>([])
const batchDialogVisible = ref(false)
const importing = ref(false)
const importResult = ref<ModelProfileImportResult | null>(null)
const importDialogVisible = ref(false)
const fileInput = ref<HTMLInputElement | null>(null)

const ownProfiles = computed(() => profiles.value.filter((profile) => !profile.platform))
const activeOwnProfiles = computed(() =>
  ownProfiles.value.filter((profile) => profile.status === 'ACTIVE'),
)
const providerOptions = computed(() =>
  Array.from(new Set(ownProfiles.value.map((profile) => profile.provider))),
)
const filteredProfiles = computed(() => {
  let list = ownProfiles.value
  if (filterProvider.value) {
    list = list.filter((profile) => profile.provider === filterProvider.value)
  }
  if (filterStatus.value) {
    list = list.filter((profile) => profile.status === filterStatus.value)
  }
  if (filterDefault.value === 'default') {
    list = list.filter((profile) => profile.isDefault)
  } else if (filterDefault.value === 'normal') {
    list = list.filter((profile) => !profile.isDefault)
  }
  if (onlyVector.value) {
    list = list.filter((profile) => profile.useForEmbedding)
  }
  return [...list].sort((left, right) => {
    if (sortBy.value === 'name') {
      return left.name.localeCompare(right.name, 'zh-CN')
    }
    if (sortBy.value === 'created') {
      return right.createdAt.localeCompare(left.createdAt)
    }
    const leftTime = left.lastTestedAt ? Date.parse(left.lastTestedAt) : -1
    const rightTime = right.lastTestedAt ? Date.parse(right.lastTestedAt) : -1
    return rightTime - leftTime
  })
})
const demoProfile = computed(() =>
  activeOwnProfiles.value.find((profile) => profile.id === demoProfileId.value) ?? null,
)

const directSample = computed(() => {
  const baseUrl = (demoProfile.value?.baseUrl || 'https://api.openai.com/v1').replace(/\/+$/, '')
  const modelName = demoProfile.value?.modelName || 'gpt-4o-mini'
  return [
    `curl ${baseUrl}/chat/completions \\`,
    '  -H "Authorization: Bearer <你的 API Key>" \\',
    '  -H "Content-Type: application/json" \\',
    "  -d '{",
    `    \"model\": \"${modelName}\",`,
    '    "messages": [{"role": "user", "content": "用一句话介绍你自己"}]',
    "  }'",
  ].join('\n')
})

const agentSample = computed(() => {
  const origin = typeof window === 'undefined' ? 'http://localhost:8080' : window.location.origin
  const profileId = demoProfile.value?.id ?? '<档案编号>'
  return [
    `curl -X POST ${origin}/api/v1/conversations/<会话编号>/messages \\`,
    '  -H "Authorization: Bearer <你的登录令牌>" \\',
    '  -H "Content-Type: application/json" \\',
    `  -d '{"content":"请总结这篇文献的核心贡献","modelProfileId": ${profileId}}'`,
  ].join('\n')
})

watch(
  activeOwnProfiles,
  (list) => {
    const exists = list.some((profile) => profile.id === demoProfileId.value)
    if (!exists) {
      demoProfileId.value = list.find((profile) => profile.isDefault)?.id ?? list[0]?.id ?? null
    }
  },
  { immediate: true },
)

async function runDemo(): Promise<void> {
  if (!demoProfile.value) {
    ElMessage.warning('请先新建模型档案并填写 API Key')
    return
  }
  demoRunning.value = true
  demoError.value = ''
  demoResult.value = null
  try {
    demoResult.value = await demoModelProfile(
      demoProfile.value.id,
      demoPrompt.value.trim() || undefined,
    )
    ElMessage.success('调用成功，可在下方查看回答与耗时')
  } catch (error) {
    demoError.value = messageOf(error, '模型调用失败，请检查 BaseURL 与 API Key')
  } finally {
    demoRunning.value = false
  }
}

async function copySample(text: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('示例已复制')
  } catch {
    ElMessage.error('复制失败，请手动选择文本')
  }
}

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadModel(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    model.value = await fetchModelSettings()
  } catch (error) {
    model.value = null
    errorMessage.value = messageOf(error, '模型配置加载失败')
  } finally {
    loading.value = false
  }
}

async function loadProfiles(): Promise<void> {
  await modelStore.refresh()
  if (modelStore.error) {
    ElMessage.error(modelStore.error)
  }
}

function openCreate(): void {
  editingProfile.value = null
  dialogVisible.value = true
}

function openEdit(row: ModelProfile): void {
  editingProfile.value = row
  dialogVisible.value = true
}

/** 新建/编辑由共享弹窗完成，成功后刷新列表即可 */
async function handleSaved(): Promise<void> {
  await loadProfiles()
}

/** 切换向量来源后必须重建：为本人全部项目重新生成分块向量 */
async function handleRebuild(row: ModelProfile): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `将为「${row.name}」重建你名下全部项目的检索向量，过程中会消耗向量模型额度且检索质量短暂波动，是否继续？`,
      '重建向量',
      { type: 'warning', confirmButtonText: '开始重建', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  rebuildingId.value = row.id
  try {
    const result = await rebuildModelVectors(row.id)
    ElMessage.success(`已投递 ${result.projects} 个项目的向量重建任务`)
  } catch (error) {
    ElMessage.error(messageOf(error, '向量重建失败'))
  } finally {
    rebuildingId.value = null
  }
}

/** 演示模式切换：后端记录为手动设置，开关状态全局同步 */
async function handleDemoModeChange(enabled: boolean): Promise<void> {
  demoModeSaving.value = true
  try {
    const preference = await modelStore.toggleDemoMode(enabled)
    ElMessage.success(
      preference.demoMode ? '已开启离线演示，不调用真实模型' : '已切换为真实调用',
    )
  } catch (error) {
    ElMessage.error(messageOf(error, '演示模式切换失败，请稍后重试'))
  } finally {
    demoModeSaving.value = false
  }
}

/** 主模型失败自动回退平台：默认关闭，开启后由服务端执行一次重跑 */
async function handleFallbackChange(enabled: boolean): Promise<void> {
  fallbackSaving.value = true
  try {
    const preference = await modelStore.toggleFallback(enabled)
    ElMessage.success(
      preference.fallbackEnabled ? '已开启自动回退平台模型' : '已关闭自动回退',
    )
  } catch (error) {
    ElMessage.error(messageOf(error, '回退开关切换失败，请稍后重试'))
  } finally {
    fallbackSaving.value = false
  }
}

async function handleTest(row: ModelProfile): Promise<void> {
  testingId.value = row.id
  try {
    const result = await testModelProfile(row.id)
    if (result.demoModeDisabled) {
      // 真实档案测试通过后自动解除演示模式，同步开关并提示
      await modelStore.loadPreference()
      ElMessage.success(
        `连通成功：${result.modelName}，${result.latencyMs}ms；已自动切换为真实调用`,
      )
    } else {
      ElMessage.success(`连通成功：${result.modelName}，${result.latencyMs}ms`)
    }
    await loadProfiles()
  } catch (error) {
    ElMessage.error(messageOf(error, '连通性测试失败'))
  } finally {
    testingId.value = null
  }
}

async function handleDelete(row: ModelProfile): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除模型档案「${row.name}」？删除后不可再被会话引用。`, '删除模型档案', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await deleteModelProfile(row.id)
    ElMessage.success('模型档案已删除')
    await loadProfiles()
  } catch (error) {
    ElMessage.error(messageOf(error, '删除失败'))
  }
}

function handleSelectionChange(rows: ModelProfile[]): void {
  selectedRows.value = rows
}

/** 设为账号默认模型 */
async function handleSetDefault(row: ModelProfile): Promise<void> {
  try {
    await setDefaultModelProfile(row.id)
    ElMessage.success(`已将「${row.name}」设为默认模型`)
    await loadProfiles()
  } catch (error) {
    ElMessage.error(messageOf(error, '默认模型设置失败'))
  }
}

/** 启用/停用：停用后不再出现在切换面板，停用默认档案会同时取消默认 */
async function handleToggleStatus(row: ModelProfile): Promise<void> {
  const next = row.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  if (next === 'DISABLED' && row.isDefault) {
    try {
      await ElMessageBox.confirm(
        `「${row.name}」当前是账号默认模型，停用后将恢复平台默认，是否继续？`,
        '停用模型',
        { type: 'warning', confirmButtonText: '停用', cancelButtonText: '取消' },
      )
    } catch {
      return
    }
  }
  statusUpdatingId.value = row.id
  try {
    await updateModelProfileStatus(row.id, next)
    ElMessage.success(next === 'ACTIVE' ? '档案已启用' : '档案已停用')
    await loadProfiles()
  } catch (error) {
    ElMessage.error(messageOf(error, '状态切换失败'))
  } finally {
    statusUpdatingId.value = null
  }
}

/** 复制档案：密钥由服务端密文复制，前端不接触明文 */
async function handleDuplicate(row: ModelProfile): Promise<void> {
  duplicatingId.value = row.id
  try {
    const copy = await duplicateModelProfile(row.id)
    ElMessage.success(`已复制为「${copy.name}」`)
    await loadProfiles()
  } catch (error) {
    ElMessage.error(messageOf(error, '复制失败'))
  } finally {
    duplicatingId.value = null
  }
}

/** 批量测试：并发≤3，结果按失败优先排序 */
async function handleBatchTest(): Promise<void> {
  const rows = [...selectedRows.value]
  if (rows.length === 0) {
    ElMessage.warning('请先勾选要测试的档案')
    return
  }
  batchTesting.value = true
  const results: BatchTestRow[] = []
  const queue = [...rows]
  const workers = Array.from({ length: Math.min(3, queue.length) }, async () => {
    while (queue.length > 0) {
      const row = queue.shift()
      if (!row) {
        return
      }
      try {
        const result = await testModelProfile(row.id)
        results.push({
          id: row.id,
          name: row.name,
          success: true,
          latencyMs: result.latencyMs,
          message: '',
          demoModeDisabled: result.demoModeDisabled,
        })
      } catch (error) {
        results.push({
          id: row.id,
          name: row.name,
          success: false,
          latencyMs: 0,
          message: messageOf(error, '测试失败'),
          demoModeDisabled: false,
        })
      }
    }
  })
  await Promise.all(workers)
  results.sort((left, right) => Number(left.success) - Number(right.success))
  batchResult.value = results
  batchDialogVisible.value = true
  if (results.some((item) => item.demoModeDisabled)) {
    await modelStore.loadPreference()
  }
  await loadProfiles()
  batchTesting.value = false
}

/** 批量删除：逐条软删除，最多 3 个并发 */
async function handleBatchDelete(): Promise<void> {
  const rows = [...selectedRows.value]
  if (rows.length === 0) {
    ElMessage.warning('请先勾选要删除的档案')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认删除选中的 ${rows.length} 个模型档案？删除后不可再被会话引用。`,
      '批量删除',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  let success = 0
  let failed = 0
  const queue = [...rows]
  const workers = Array.from({ length: Math.min(3, queue.length) }, async () => {
    while (queue.length > 0) {
      const row = queue.shift()
      if (!row) {
        return
      }
      try {
        await deleteModelProfile(row.id)
        success++
      } catch {
        failed++
      }
    }
  })
  await Promise.all(workers)
  ElMessage.success(failed === 0
    ? `已删除 ${success} 个档案`
    : `已删除 ${success} 个，${failed} 个失败`)
  await loadProfiles()
}

/** 导出 JSON：只含配置字段，不含任何密钥 */
async function handleExport(): Promise<void> {
  try {
    const items = await fetchModelProfileExport()
    if (items.length === 0) {
      ElMessage.warning('当前没有可导出的模型档案')
      return
    }
    const blob = new Blob([JSON.stringify(items, null, 2)], { type: 'application/json' })
    const url = URL.createObjectURL(blob)
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = `model-profiles-${new Date().toISOString().slice(0, 10)}.json`
    anchor.click()
    URL.revokeObjectURL(url)
    ElMessage.success(`已导出 ${items.length} 条配置（不含密钥）`)
  } catch (error) {
    ElMessage.error(messageOf(error, '导出失败'))
  }
}

function triggerImport(): void {
  fileInput.value?.click()
}

/** 导入 JSON：支持数组或 { items: [] }，逐行展示失败原因 */
async function handleFileChange(event: Event): Promise<void> {
  const target = event.target as HTMLInputElement
  const file = target.files?.[0]
  if (!file) {
    return
  }
  importing.value = true
  try {
    const parsed = JSON.parse(await file.text())
    const items = Array.isArray(parsed)
      ? parsed
      : Array.isArray(parsed?.items) ? parsed.items : null
    if (!items) {
      throw new Error('JSON 需为数组或包含 items 数组')
    }
    importResult.value = await importModelProfiles(items)
    importDialogVisible.value = true
    await loadProfiles()
    ElMessage.success(
      `导入完成：成功 ${importResult.value.created} 条，失败 ${importResult.value.failed.length} 条`,
    )
  } catch (error) {
    ElMessage.error(messageOf(error, '导入失败，请检查 JSON 格式'))
  } finally {
    importing.value = false
    target.value = ''
  }
}

function handleRowCommand(command: { action: string; row: ModelProfile }): void {
  switch (command.action) {
    case 'default':
      void handleSetDefault(command.row)
      break
    case 'rebuild':
      void handleRebuild(command.row)
      break
    case 'status':
      void handleToggleStatus(command.row)
      break
    case 'duplicate':
      void handleDuplicate(command.row)
      break
    case 'delete':
      void handleDelete(command.row)
      break
    default:
      break
  }
}

function formatTime(value: string | null): string {
  return value ? value.replace('T', ' ').slice(0, 16) : ''
}

function lastTestText(row: ModelProfile): string {
  if (!row.lastTestedAt) {
    return '未测试'
  }
  const time = formatTime(row.lastTestedAt)
  return row.lastLatencyMs != null ? `${time} · ${row.lastLatencyMs}ms` : time
}

onMounted(() => {
  void loadModel()
  void loadProfiles()
  void modelStore.loadPreference()
})
</script>

<template>
  <section class="settings-page">
    <SettingsNav />
    <header class="page-header">
      <div class="page-header-main">
        <h2 class="page-title">AI 设置</h2>
        <p class="page-desc">
          平台模型由服务端环境变量控制；你也可以绑定自己的模型服务（BYOK），密钥加密存储、接口不回显。
        </p>
      </div>
      <el-button class="quota-button" @click="$router.push('/settings/quota')">
        查看 AI 额度与用量 →
      </el-button>
    </header>

    <StateWrapper :loading="loading" :error="errorMessage" :empty="false" @retry="loadModel">
      <template #loading>
        <LoadingSkeleton :rows="4" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadModel" />
      </template>
      <div v-if="model" class="settings-grid">
        <el-card shadow="never" class="settings-card">
          <template #header>
            <div class="card-header">
              <span>当前平台模型</span>
              <el-tag size="small" :type="model.degraded ? 'warning' : 'success'">
                {{ model.degraded ? '离线降级' : '已接入' }}
              </el-tag>
            </div>
          </template>
          <el-descriptions :column="1" border>
            <el-descriptions-item label="供应商">{{ model.provider }}</el-descriptions-item>
            <el-descriptions-item label="对话模型">{{ model.chatModel }}</el-descriptions-item>
            <el-descriptions-item label="向量模型">{{ model.embeddingModel }}</el-descriptions-item>
            <el-descriptions-item label="向量维度">{{ model.embeddingDim }}</el-descriptions-item>
            <el-descriptions-item label="密钥状态">
              {{ model.configured ? '已配置（不展示内容）' : '未配置' }}
            </el-descriptions-item>
          </el-descriptions>
        </el-card>

        <el-card shadow="never" class="settings-card">
          <template #header>降级与配置说明</template>
          <el-alert
            :title="model.note"
            :type="model.degraded ? 'warning' : 'success'"
            :closable="false"
            show-icon
          />
          <ul class="env-list">
            <li><code>MODEL_PROVIDER</code>：bailian / mock</li>
            <li><code>MODEL_BASE_URL</code>：百炼 OpenAI 兼容端点</li>
            <li><code>MODEL_API_KEY</code>：服务端环境变量，禁止下发到前端</li>
            <li><code>MODEL_EMBEDDING_DIM</code>：写入即锁定，变更需重建向量</li>
          </ul>
        </el-card>
      </div>

      <el-card
        shadow="never"
        class="settings-card demo-mode-card"
        :data-feature="AGENT_FEATURES.modelDemoMode"
      >
        <template #header>
          <div class="card-header">
            <span>演示模式（离线 / 真实调用）</span>
            <el-tag size="small" :type="demoMode ? 'warning' : 'success'">
              {{ demoMode ? '离线演示' : '真实调用' }}
            </el-tag>
          </div>
        </template>
        <div class="demo-mode-row">
          <div class="demo-mode-text">
            <p class="demo-mode-title">开启后强制使用离线 Mock 模型</p>
            <p class="demo-mode-desc">
              {{
                demoMode
                  ? '所有 Agent 调用使用离线 Mock，不调用真实 Key、不扣平台额度。'
                  : '按所选模型真实调用，可能产生 token 消耗；BYOK 不扣平台额度。'
              }}
            </p>
            <p v-if="defaultDemoMode" class="demo-mode-desc">
              平台当前未配置真实模型，新账号默认开启演示模式。
            </p>
          </div>
          <el-switch
            :model-value="demoMode"
            :loading="demoModeSaving"
            @update:model-value="handleDemoModeChange"
          />
        </div>
        <div class="demo-mode-row fallback-row">
          <div class="demo-mode-text">
            <p class="demo-mode-title">主模型失败自动回退平台</p>
            <p class="demo-mode-desc">
              {{
                platformAllowed
                  ? 'BYOK 主模型调用失败时，自动用平台默认模型重跑一次；回答会标注已回退，平台调用按次扣额度。'
                  : '平台 API Key 仅对演示账号开放，当前账号不可回退到平台模型；请使用自己的模型 API Key。'
              }}
            </p>
          </div>
          <el-switch
            :model-value="fallbackEnabled"
            :loading="fallbackSaving"
            :disabled="!platformAllowed"
            @update:model-value="handleFallbackChange"
          />
        </div>
      </el-card>

      <el-card
        shadow="never"
        class="settings-card demo-card"
        :data-feature="AGENT_FEATURES.modelApiDemo"
      >
        <template #header>
          <div class="card-header">
            <span>调用演示（真实发起一次模型请求）</span>
            <el-tag size="small" type="info">服务端使用密钥</el-tag>
          </div>
        </template>
        <el-alert
          title="选择一条自有档案后点击「发送演示请求」，由服务端使用加密存储的 Key 调用模型；页面只展示回答与耗时，不返回密钥。"
          type="info"
          :closable="false"
          show-icon
        />
        <div class="demo-controls">
          <el-select
            v-model="demoProfileId"
            size="small"
            class="demo-select"
            placeholder="选择模型档案"
            :disabled="activeOwnProfiles.length === 0"
          >
            <el-option
              v-for="profile in activeOwnProfiles"
              :key="profile.id"
              :value="profile.id"
              :label="`${profile.name} · ${profile.modelName}`"
            />
          </el-select>
          <el-input
            v-model="demoPrompt"
            size="small"
            class="demo-prompt"
            maxlength="500"
            placeholder="演示问题（留空使用默认问题）"
          />
          <el-button
            size="small"
            type="primary"
            :loading="demoRunning"
            :disabled="!demoProfile"
            @click="runDemo"
          >
            发送演示请求
          </el-button>
        </div>

        <el-empty
          v-if="activeOwnProfiles.length === 0"
          description="先在下方「个人 API 密钥」中新建并启用档案"
          :image-size="56"
        />

        <el-alert
          v-if="demoError"
          class="demo-alert"
          :title="demoError"
          type="error"
          :closable="false"
          show-icon
        />

        <div v-if="demoResult" class="demo-result">
          <div class="demo-meta">
            <span>模型：{{ demoResult.modelName }}</span>
            <span>耗时：{{ demoResult.latencyMs }}ms</span>
            <span>tokens：{{ demoResult.promptTokens }} / {{ demoResult.completionTokens }}</span>
          </div>
          <p class="demo-answer">{{ demoResult.answer || '（模型返回空内容）' }}</p>
        </div>

        <div class="demo-code">
          <div class="demo-code-head">
            <el-radio-group v-model="codeTab" size="small">
              <el-radio-button value="direct">直连模型端点</el-radio-button>
              <el-radio-button value="agent">通过本系统 Agent</el-radio-button>
            </el-radio-group>
            <el-button
              link
              type="primary"
              size="small"
              @click="copySample(codeTab === 'direct' ? directSample : agentSample)"
            >
              复制示例
            </el-button>
          </div>
          <pre class="code-block">{{ codeTab === 'direct' ? directSample : agentSample }}</pre>
        </div>
      </el-card>

      <el-card
        shadow="never"
        class="settings-card profiles-card"
        :data-feature="AGENT_FEATURES.modelByok"
      >
        <template #header>
          <div class="card-header">
            <span>个人 API 密钥（BYOK）</span>
            <el-button
              size="small"
              type="primary"
              :data-feature="AGENT_FEATURES.modelAdd"
              @click="openCreate"
            >
              添加模型
            </el-button>
          </div>
        </template>
        <el-alert
          title="使用自有模型档案的对话不扣平台积分，只记录 token 与预估费用；密钥仅加密存储，任何接口都不回显。"
          type="info"
          :closable="false"
          show-icon
        />

        <div class="table-toolbar">
          <div class="toolbar-left">
            <el-select
              v-model="filterProvider"
              size="small"
              clearable
              placeholder="供应商"
              class="filter-select"
            >
              <el-option
                v-for="provider in providerOptions"
                :key="provider"
                :value="provider"
                :label="provider"
              />
            </el-select>
            <el-select v-model="filterStatus" size="small" class="filter-select">
              <el-option value="" label="全部状态" />
              <el-option value="ACTIVE" label="已启用" />
              <el-option value="DISABLED" label="已停用" />
            </el-select>
            <el-select v-model="filterDefault" size="small" class="filter-select">
              <el-option value="all" label="默认：全部" />
              <el-option value="default" label="仅默认" />
              <el-option value="normal" label="非默认" />
            </el-select>
            <el-checkbox v-model="onlyVector">仅向量来源</el-checkbox>
            <el-select v-model="sortBy" size="small" class="filter-select">
              <el-option value="recent" label="最近测试优先" />
              <el-option value="name" label="按名称" />
              <el-option value="created" label="按创建时间" />
            </el-select>
          </div>
          <div class="toolbar-right">
            <el-button
              size="small"
              :loading="batchTesting"
              :disabled="selectedRows.length === 0"
              @click="handleBatchTest"
            >
              批量测试{{ selectedRows.length ? `（${selectedRows.length}）` : '' }}
            </el-button>
            <el-button
              size="small"
              type="danger"
              plain
              :disabled="selectedRows.length === 0"
              @click="handleBatchDelete"
            >
              批量删除
            </el-button>
            <el-button size="small" :loading="importing" @click="triggerImport">导入 JSON</el-button>
            <el-button size="small" @click="handleExport">导出 JSON</el-button>
            <input
              ref="fileInput"
              type="file"
              accept=".json,application/json"
              class="file-input"
              @change="handleFileChange"
            />
          </div>
        </div>

        <el-table
          v-loading="profilesLoading"
          :data="filteredProfiles"
          row-key="id"
          size="small"
          class="profile-table"
          @selection-change="handleSelectionChange"
        >
          <el-table-column type="selection" width="42" />
          <el-table-column prop="name" label="名称" min-width="120" />
          <el-table-column prop="provider" label="供应商" width="140" />
          <el-table-column prop="modelName" label="模型 ID" min-width="140" />
          <el-table-column label="状态" width="88">
            <template #default="{ row }">
              <el-tag size="small" :type="row.status === 'ACTIVE' ? 'success' : 'info'">
                {{ row.status === 'ACTIVE' ? '启用' : '停用' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="默认" width="70">
            <template #default="{ row }">
              <el-tag v-if="row.isDefault" size="small">默认</el-tag>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="向量" width="140">
            <template #default="{ row }">
              <el-tag v-if="row.useForEmbedding" size="small" type="success">
                {{ row.embeddingModelName || '向量' }}
              </el-tag>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="最近测试" min-width="160">
            <template #default="{ row }">{{ lastTestText(row) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="190" fixed="right">
            <template #default="{ row }">
              <el-button
                link
                size="small"
                :loading="testingId === row.id"
                @click="handleTest(row)"
              >
                测试
              </el-button>
              <el-button link size="small" @click="openEdit(row)">编辑</el-button>
              <el-dropdown trigger="click" @command="handleRowCommand">
                <el-button
                  link
                  size="small"
                  :loading="statusUpdatingId === row.id || duplicatingId === row.id"
                >
                  更多
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item
                      :command="{ action: 'default', row }"
                      :disabled="row.isDefault || row.status !== 'ACTIVE'"
                    >
                      设为默认
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-if="row.useForEmbedding"
                      :command="{ action: 'rebuild', row }"
                    >
                      重建向量
                    </el-dropdown-item>
                    <el-dropdown-item :command="{ action: 'status', row }">
                      {{ row.status === 'ACTIVE' ? '停用' : '启用' }}
                    </el-dropdown-item>
                    <el-dropdown-item :command="{ action: 'duplicate', row }">
                      复制档案
                    </el-dropdown-item>
                    <el-dropdown-item divided :command="{ action: 'delete', row }">
                      删除
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </template>
          </el-table-column>
          <template #empty>
            <div class="table-empty">
              <p v-if="ownProfiles.length === 0">
                还没有自有模型档案；使用 BYOK 不扣平台积分
              </p>
              <p v-else>没有匹配筛选条件的档案</p>
              <el-button
                v-if="ownProfiles.length === 0"
                type="primary"
                size="small"
                @click="openCreate"
              >
                添加第一个模型
              </el-button>
            </div>
          </template>
        </el-table>
      </el-card>
    </StateWrapper>

    <MemorySection />

    <el-dialog v-model="batchDialogVisible" title="批量测试结果" width="540px">
      <el-table :data="batchResult" size="small">
        <el-table-column prop="name" label="档案" min-width="120" />
        <el-table-column label="结果" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.success ? 'success' : 'danger'">
              {{ row.success ? '通过' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="详情" min-width="160">
          <template #default="{ row }">
            {{ row.success ? `${row.latencyMs}ms` : row.message }}
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>

    <el-dialog v-model="importDialogVisible" title="导入结果" width="560px">
      <p class="import-summary">成功导入 {{ importResult?.created ?? 0 }} 条</p>
      <template v-if="importResult && importResult.failed.length > 0">
        <el-alert
          type="warning"
          :closable="false"
          title="以下行导入失败"
          show-icon
        />
        <el-table :data="importResult.failed" size="small" class="import-failed-table">
          <el-table-column prop="index" label="行号" width="70" />
          <el-table-column prop="name" label="名称" min-width="120" />
          <el-table-column prop="reason" label="原因" min-width="180" />
        </el-table>
      </template>
    </el-dialog>

    <ModelProfileDialog
      v-model="dialogVisible"
      :profile="editingProfile"
      @saved="handleSaved"
    />
  </section>
</template>

<style scoped>
.settings-page {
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

.page-header-main {
  min-width: 0;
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

.quota-button {
  flex-shrink: 0;
}

.settings-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: var(--space-4);
}

.settings-card {
  border-radius: var(--radius-lg);
}

.profiles-card {
  margin-top: var(--space-4);
}

.demo-card {
  margin-top: var(--space-4);
}

.demo-controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-3);
}

.demo-select {
  width: 220px;
}

.demo-prompt {
  flex: 1;
  min-width: 220px;
}

.demo-alert {
  margin-top: var(--space-2);
}

.demo-result {
  margin-top: var(--space-3);
  padding: var(--space-3);
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.demo-meta {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.demo-answer {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  line-height: 1.8;
  color: var(--color-text-primary);
  white-space: pre-wrap;
}

.demo-code {
  margin-top: var(--space-3);
}

.demo-code-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.code-block {
  margin: var(--space-2) 0 0;
  padding: var(--space-3);
  overflow-x: auto;
  font-family: var(--font-family-mono, monospace);
  font-size: 12px;
  line-height: 1.7;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
  white-space: pre;
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.demo-mode-card {
  margin-top: var(--space-4);
}

.demo-mode-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
}

.fallback-row {
  margin-top: var(--space-3);
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
}

.demo-mode-title {
  margin: 0 0 4px;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.demo-mode-desc {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-tertiary);
}

.env-list {
  margin: var(--space-3) 0 0;
  padding-left: var(--space-4);
  font-size: var(--font-size-sm);
  line-height: 1.9;
  color: var(--color-text-secondary);
}

.env-list code {
  padding: 0 4px;
  background-color: var(--color-bg-page);
  border-radius: var(--radius-sm);
}

.table-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  margin-top: var(--space-3);
}

.toolbar-left,
.toolbar-right {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.filter-select {
  width: 140px;
}

.file-input {
  display: none;
}

.table-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-4) 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.table-empty p {
  margin: 0;
}

.import-summary {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.import-failed-table {
  margin-top: var(--space-2);
}

.profile-table {
  margin-top: var(--space-3);
}
</style>
