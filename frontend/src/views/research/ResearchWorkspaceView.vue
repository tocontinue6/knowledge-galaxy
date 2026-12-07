<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { fetchProjects } from '@/api/project'
import { usePreferredProject } from '@/composables/usePreferredProject'
import { isApiError } from '@/request/error'
import type { Project } from '@/types/project'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import ResearchResourcePanel from './components/ResearchResourcePanel.vue'
import { RESEARCH_RESOURCES } from './researchResources'

/** 个人项目量远小于 100，一次取满用于下拉选择 */
const PROJECT_PAGE_SIZE = 100

const route = useRoute()

const projects = ref<Project[]>([])
const { selectedProjectId, remember, pickDefault } = usePreferredProject()
const projectsLoading = ref(true)
const projectsError = ref('')
const activeTab = ref<string>(RESEARCH_RESOURCES[0].key)

/** 项目内路由带上 :id，全局路由 /research 没有该参数，需要用户自己选项目 */
const routeProjectId = computed(() => Number(route.params.id ?? 0))
const isProjectContext = computed(() => routeProjectId.value > 0)
const projectId = computed(() =>
  isProjectContext.value ? routeProjectId.value : selectedProjectId.value,
)
const currentProjectName = computed(
  () => projects.value.find((project) => project.id === projectId.value)?.name ?? '',
)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadProjects(): Promise<void> {
  projectsLoading.value = true
  projectsError.value = ''
  try {
    const result = await fetchProjects({ pageNum: 1, pageSize: PROJECT_PAGE_SIZE })
    projects.value = result.records
    // 全局入口优先选中上次项目或含知识的项目，避免用户面对空白页
    if (!isProjectContext.value) {
      selectedProjectId.value = await pickDefault(result.records)
    }
  } catch (error) {
    projects.value = []
    // 项目内路由不依赖项目列表（只用于展示名称），加载失败不阻断工作台
    if (!isProjectContext.value) {
      projectsError.value = resolveErrorMessage(error, '项目列表加载失败，请稍后重试')
    }
  } finally {
    projectsLoading.value = false
  }
}

onMounted(loadProjects)

watch(projectId, () => {
  if (!isProjectContext.value) {
    remember(selectedProjectId.value)
  }
})
</script>

<template>
  <section class="research-workspace">
    <header class="page-header">
      <div>
        <h2 class="page-title">科研过程管理</h2>
        <p class="page-desc">
          按想法、数据集、模型算法、实验记录与科研成果沉淀研究过程；每条记录都归属当前项目，删除后不可恢复。
          <span v-if="currentProjectName" class="page-desc-project">当前项目：{{ currentProjectName }}</span>
        </p>
      </div>
      <el-select
        v-if="!isProjectContext"
        v-model="selectedProjectId"
        class="project-select"
        placeholder="选择项目"
        filterable
        :loading="projectsLoading"
      >
        <el-option
          v-for="project in projects"
          :key="project.id"
          :value="project.id"
          :label="project.name"
        />
      </el-select>
    </header>

    <StateWrapper
      :loading="projectsLoading"
      :error="projectsError"
      :empty="!projectId"
      @retry="loadProjects"
    >
      <template #loading>
        <LoadingSkeleton :rows="6" />
      </template>
      <template #error>
        <ErrorState :message="projectsError" @retry="loadProjects" />
      </template>
      <template #empty>
        <EmptyState
          title="暂无可管理的项目"
          description="先创建项目，再回到这里记录科研想法、数据集、模型算法、实验记录与科研成果"
        />
      </template>

      <el-card shadow="never" class="workspace-card">
        <el-tabs v-model="activeTab">
          <el-tab-pane
            v-for="resource in RESEARCH_RESOURCES"
            :key="resource.key"
            :label="resource.label"
            :name="resource.key"
            lazy
          >
            <ResearchResourcePanel :project-id="projectId" :config="resource" />
          </el-tab-pane>
        </el-tabs>
      </el-card>
    </StateWrapper>
  </section>
</template>

<style scoped>
.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  margin-bottom: var(--space-5);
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

.page-desc-project {
  margin-left: var(--space-2);
  color: var(--color-text-secondary);
}

.project-select {
  width: 220px;
  flex: none;
}

.workspace-card {
  border-radius: var(--radius-lg);
}

@media (max-width: 900px) {
  .page-header {
    flex-direction: column;
  }

  .project-select {
    width: 100%;
  }
}
</style>
