<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchModelSettings } from '@/api/settings'
import {
  deleteModelProfile,
  demoModelProfile,
  fetchModelProfiles,
  testModelProfile,
} from '@/api/modelProfile'
import { isApiError } from '@/request/error'
import { AGENT_FEATURES } from '@/config/features'
import type { ModelSettings } from '@/types/settings'
import type { ModelProfile, ModelProfileDemoResult } from '@/types/modelProfile'
import StateWrapper from '@/components/common/StateWrapper.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import SettingsNav from '@/components/settings/SettingsNav.vue'
import ModelProfileDialog from '@/components/model/ModelProfileDialog.vue'

const loading = ref(true)
const errorMessage = ref('')
const model = ref<ModelSettings | null>(null)

const profiles = ref<ModelProfile[]>([])
const profilesLoading = ref(false)
/** 模型添加/编辑弹窗与对话页共用同一组件，避免两套表单逻辑 */
const dialogVisible = ref(false)
const editingProfile = ref<ModelProfile | null>(null)
const testingId = ref<number | null>(null)

/** 调用演示：选一条自有档案，由服务端用加密存储的 Key 真实调用一次 */
const demoProfileId = ref<number | null>(null)
const demoPrompt = ref('')
const demoRunning = ref(false)
const demoResult = ref<ModelProfileDemoResult | null>(null)
const demoError = ref('')
const codeTab = ref<'direct' | 'agent'>('direct')

const ownProfiles = computed(() => profiles.value.filter((profile) => !profile.platform))
const demoProfile = computed(() =>
  ownProfiles.value.find((profile) => profile.id === demoProfileId.value) ?? null,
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
  ownProfiles,
  (list) => {
    if (demoProfileId.value === null && list.length > 0) {
      demoProfileId.value = list.find((profile) => profile.isDefault)?.id ?? list[0].id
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
  profilesLoading.value = true
  try {
    profiles.value = await fetchModelProfiles()
  } catch (error) {
    ElMessage.error(messageOf(error, '模型档案加载失败'))
  } finally {
    profilesLoading.value = false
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

async function handleTest(row: ModelProfile): Promise<void> {
  testingId.value = row.id
  try {
    const result = await testModelProfile(row.id)
    ElMessage.success(`连通成功：${result.modelName}，${result.latencyMs}ms`)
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

onMounted(() => {
  void loadModel()
  void loadProfiles()
})
</script>

<template>
  <section class="settings-page">
    <SettingsNav />
    <header class="page-header">
      <h2 class="page-title">AI 设置</h2>
      <p class="page-desc">
        平台模型由服务端环境变量控制；你也可以绑定自己的模型服务（BYOK），密钥加密存储、接口不回显。
      </p>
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
            :disabled="ownProfiles.length === 0"
          >
            <el-option
              v-for="profile in ownProfiles"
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
          v-if="ownProfiles.length === 0"
          description="先在下方「个人 API 密钥」中新建档案并填写 Key"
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
        <el-table v-loading="profilesLoading" :data="profiles" size="small" class="profile-table">
          <el-table-column prop="name" label="名称" min-width="120" />
          <el-table-column prop="provider" label="供应商" width="150" />
          <el-table-column prop="modelName" label="模型" min-width="140" />
          <el-table-column label="密钥" width="110">
            <template #default="{ row }">
              {{ row.hasKey ? row.keyMask : '未配置' }}
            </template>
          </el-table-column>
          <el-table-column label="默认" width="70">
            <template #default="{ row }">
              <el-tag v-if="row.isDefault" size="small">默认</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="210">
            <template #default="{ row }">
              <el-button
                link
                size="small"
                :loading="testingId === row.id"
                @click="handleTest(row)"
              >
                测试
              </el-button>
              <el-button link size="small" :disabled="row.platform" @click="openEdit(row)">
                编辑
              </el-button>
              <el-button
                link
                size="small"
                type="danger"
                :disabled="row.platform"
                @click="handleDelete(row)"
              >
                删除
              </el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-empty
          v-if="!profilesLoading && profiles.length === 0"
          description="还没有自有模型档案"
          :image-size="60"
        />
      </el-card>
    </StateWrapper>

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

.profile-table {
  margin-top: var(--space-3);
}
</style>
