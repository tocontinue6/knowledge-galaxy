<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { fetchModelSettings } from '@/api/settings'
import { isApiError } from '@/request/error'
import type { ModelSettings } from '@/types/settings'
import StateWrapper from '@/components/common/StateWrapper.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

const loading = ref(true)
const errorMessage = ref('')
const model = ref<ModelSettings | null>(null)

async function loadModel(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    model.value = await fetchModelSettings()
  } catch (error) {
    model.value = null
    errorMessage.value = isApiError(error) && error.message ? error.message : '模型配置加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(loadModel)
</script>

<template>
  <section class="settings-page">
    <header class="page-header">
      <h2 class="page-title">AI 设置</h2>
      <p class="page-desc">模型参数由服务端环境变量控制，这里只读展示，避免在浏览器侧暴露密钥。</p>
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
              <span>当前模型</span>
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
</style>
