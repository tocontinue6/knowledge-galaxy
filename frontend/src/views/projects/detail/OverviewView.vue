<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { fetchProjectOverview } from '@/api/project'
import { isApiError } from '@/request/error'
import type { ProjectOverview } from '@/types/project'
import { formatDateTime } from '@/utils/format'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import ProjectStatusTag from '@/components/project/ProjectStatusTag.vue'

const route = useRoute()

const projectId = computed(() => Number(route.params.id ?? 0))
const overview = ref<ProjectOverview | null>(null)
const loading = ref(true)
const errorMessage = ref('')

/** 五个计数卡：文件、文献、知识、对话、待处理任务 */
const metrics = computed(() => {
  const data = overview.value
  if (!data) {
    return []
  }
  return [
    { label: '文件', value: data.fileCount },
    { label: '文献', value: data.paperCount },
    { label: '知识', value: data.knowledgeCount },
    { label: '对话', value: data.conversationCount },
    { label: '待处理任务', value: data.pendingTaskCount },
  ]
})

async function loadOverview(): Promise<void> {
  const projectId = Number(route.params.id ?? 0)
  if (!Number.isFinite(projectId) || projectId <= 0) {
    overview.value = null
    errorMessage.value = '项目编号不合法'
    loading.value = false
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    overview.value = await fetchProjectOverview(projectId)
  } catch (error) {
    overview.value = null
    errorMessage.value = isApiError(error) && error.message ? error.message : '项目概览加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

watch(() => route.params.id, loadOverview, { immediate: true })
</script>

<template>
  <StateWrapper :loading="loading" :error="errorMessage" :empty="!overview" @retry="loadOverview">
    <template #loading>
      <LoadingSkeleton :rows="4" />
    </template>
    <template #error>
      <ErrorState :message="errorMessage" @retry="loadOverview" />
    </template>
    <template #empty>
      <EmptyState title="暂无概览数据" description="项目创建后这里会展示统计信息" />
    </template>
    <div v-if="overview" class="overview">
      <div class="metric-grid">
        <el-card v-for="metric in metrics" :key="metric.label" shadow="never" class="metric-card">
          <p class="metric-label">{{ metric.label }}</p>
          <p class="metric-value">{{ metric.value }}</p>
        </el-card>
      </div>

      <el-card shadow="never" class="info-card">
        <template #header>项目信息</template>
        <el-descriptions :column="2" border>
          <el-descriptions-item label="项目名称">{{ overview.name }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <ProjectStatusTag :status="overview.status" />
          </el-descriptions-item>
          <el-descriptions-item label="研究领域">{{ overview.researchField || '未填写' }}</el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ formatDateTime(overview.createdAt) }}</el-descriptions-item>
        </el-descriptions>
      </el-card>

      <el-card shadow="never" class="info-card">
        <template #header>研究入口</template>
        <div class="quick-links">
          <RouterLink class="quick-link" :to="{ name: 'project-graph', params: { id: projectId } }">
            <span class="quick-title">知识图谱</span>
            <span class="quick-desc">查看知识节点、关系与待审核候选关系</span>
          </RouterLink>
          <RouterLink class="quick-link" :to="{ name: 'project-insights', params: { id: projectId } }">
            <span class="quick-title">科研空白</span>
            <span class="quick-desc">基于已审核知识与文献摘要分析前沿空白</span>
          </RouterLink>
          <RouterLink class="quick-link" :to="{ name: 'project-research', params: { id: projectId } }">
            <span class="quick-title">科研资产</span>
            <span class="quick-desc">管理科研想法、数据集、模型、实验与成果</span>
          </RouterLink>
          <RouterLink class="quick-link" :to="{ name: 'project-assistant', params: { id: projectId } }">
            <span class="quick-title">科研对话</span>
            <span class="quick-desc">带引用与证据定位的项目问答</span>
          </RouterLink>
        </div>
      </el-card>
    </div>
  </StateWrapper>
</template>

<style scoped>
.metric-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  gap: var(--space-4);
  margin-bottom: var(--space-5);
}

.metric-card {
  border-radius: var(--radius-lg);
}

.metric-label {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.metric-value {
  margin: 0;
  font-size: var(--font-size-display);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-tight);
  color: var(--color-text-primary);
}

.info-card {
  border-radius: var(--radius-lg);
  margin-bottom: var(--space-4);
}

.quick-links {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: var(--space-2);
}

.quick-link {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition: border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.quick-link:hover {
  border-color: var(--color-border-strong);
  background-color: var(--color-bg-hover);
}

.quick-title {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.quick-desc {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
