<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { storeToRefs } from 'pinia'
import { ElMessage } from 'element-plus'
import { fetchProject, updateProjectDefaultModel } from '@/api/project'
import { isApiError } from '@/request/error'
import { useModelStore } from '@/stores/model'
import type { Project } from '@/types/project'
import PagePlaceholder from '@/components/common/PagePlaceholder.vue'

const route = useRoute()
const projectId = computed(() => Number(route.params.id ?? 0))
const modelStore = useModelStore()
const { profiles, loading: profilesLoading } = storeToRefs(modelStore)

const project = ref<Project | null>(null)
const selectedModelId = ref(0)
const loading = ref(false)
const saving = ref(false)
const errorMessage = ref('')

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function load(): Promise<void> {
  if (!projectId.value) {
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    project.value = await fetchProject(projectId.value)
    selectedModelId.value = project.value.defaultModelProfileId ?? 0
    await modelStore.refresh()
  } catch (error) {
    errorMessage.value = messageOf(error, '项目默认模型加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

/** 保存失败时恢复原选择，避免界面与服务端状态不一致 */
async function save(): Promise<void> {
  const previous = project.value?.defaultModelProfileId ?? 0
  saving.value = true
  try {
    const updated = await updateProjectDefaultModel(
      projectId.value,
      selectedModelId.value === 0 ? null : selectedModelId.value,
    )
    project.value = updated
    selectedModelId.value = updated.defaultModelProfileId ?? 0
    ElMessage.success(
      selectedModelId.value === 0 ? '已清除项目默认模型' : '项目默认模型已保存',
    )
  } catch (error) {
    selectedModelId.value = previous
    ElMessage.error(messageOf(error, '保存失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}

watch(() => route.params.id, load)

onMounted(load)
</script>

<template>
  <section class="settings-page">
    <header class="page-header">
      <h2 class="page-title">项目设置</h2>
      <p class="page-desc">
        为项目指定默认模型；新建会话时自动使用。优先级：会话锁定 &gt; 项目默认 &gt; 账号默认 &gt; 平台默认。
      </p>
    </header>

    <el-alert
      v-if="errorMessage"
      :title="errorMessage"
      type="error"
      :closable="false"
      show-icon
    />

    <el-card shadow="never" class="settings-card" v-loading="loading">
      <template #header>
        <div class="card-header">
          <span>AI 默认模型</span>
          <el-tag size="small" type="info">{{ project?.name ?? '当前项目' }}</el-tag>
        </div>
      </template>
      <div class="model-row">
        <el-select
          v-model="selectedModelId"
          class="model-select"
          :loading="profilesLoading"
          placeholder="选择默认模型"
        >
          <el-option :value="0" label="平台默认 / 未设置" />
          <el-option
            v-for="profile in profiles.filter((item) => item.status === 'ACTIVE')"
            :key="profile.id"
            :value="profile.id"
            :label="`${profile.name} · ${profile.modelName}`"
          />
        </el-select>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </div>
      <p class="card-hint">
        项目默认只影响未锁定模型的会话；会话锁定模型优先于项目默认。
      </p>
    </el-card>

    <PagePlaceholder title="更多项目设置" description="项目信息编辑、归档与删除待实现" />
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

.settings-card {
  border-radius: var(--radius-lg);
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.model-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.model-select {
  width: 320px;
}

.card-hint {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
