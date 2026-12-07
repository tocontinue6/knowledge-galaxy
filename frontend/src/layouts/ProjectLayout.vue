<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, RouterView, useRoute } from 'vue-router'
import { fetchProject } from '@/api/project'
import { isApiError } from '@/request/error'
import type { Project } from '@/types/project'
import ProjectStatusTag from '@/components/project/ProjectStatusTag.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import NavIcon from '@/components/layout/NavIcon.vue'

interface ProjectNavItem {
  segment: string
  label: string
}

const PROJECT_NAV: ProjectNavItem[] = [
  { segment: 'overview', label: '概览' },
  { segment: 'files', label: '资料' },
  { segment: 'literature', label: '文献' },
  { segment: 'knowledge', label: '知识库' },
  { segment: 'graph', label: '知识图谱' },
  { segment: 'insights', label: '科研空白' },
  { segment: 'research', label: '科研资产' },
  { segment: 'assistant', label: '对话' },
  { segment: 'agent-runs', label: 'Agent 运行' },
  { segment: 'settings', label: '设置' },
]

const route = useRoute()

const project = ref<Project | null>(null)
const loading = ref(true)
const errorMessage = ref('')

const projectId = computed(() => Number(route.params.id ?? 0))
const pageTitle = computed(() => route.meta.title)

/** 进入项目工作台先校验归属并载入项目，顶栏展示名称与状态 */
async function loadProject(): Promise<void> {
  if (!Number.isFinite(projectId.value) || projectId.value <= 0) {
    project.value = null
    errorMessage.value = '项目编号不合法'
    loading.value = false
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    project.value = await fetchProject(projectId.value)
  } catch (error) {
    project.value = null
    errorMessage.value = isApiError(error) && error.message ? error.message : '项目加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

watch(projectId, loadProject, { immediate: true })

function menuIndex(segment: string): string {
  return `/projects/${projectId.value}/${segment}`
}

function isActive(segment: string): boolean {
  return route.path === menuIndex(segment)
}
</script>

<template>
  <div class="project-layout">
    <header class="project-header">
      <RouterLink class="back-link" to="/projects">
        <NavIcon name="arrow" :size="15" class="back-icon" />
        <span>返回项目</span>
      </RouterLink>
      <span class="header-divider"></span>
      <template v-if="project">
        <span class="project-name">{{ project.name }}</span>
        <ProjectStatusTag :status="project.status" />
        <span class="project-page">{{ pageTitle }}</span>
      </template>
      <span v-else-if="loading" class="project-name">项目加载中</span>
      <RouterLink class="header-action" :to="menuIndex('settings')">项目设置</RouterLink>
    </header>

    <div v-if="loading" class="project-content">
      <LoadingSkeleton :rows="4" />
    </div>
    <div v-else-if="errorMessage" class="project-content">
      <ErrorState :message="errorMessage" @retry="loadProject" />
    </div>
    <template v-else>
      <nav class="project-nav">
        <RouterLink
          v-for="item in PROJECT_NAV"
          :key="item.segment"
          :to="menuIndex(item.segment)"
          class="project-tab"
          :class="{ 'is-active': isActive(item.segment) }"
        >
          {{ item.label }}
        </RouterLink>
      </nav>
      <main class="project-content">
        <RouterView />
      </main>
    </template>
  </div>
</template>

<style scoped>
.project-layout {
  display: flex;
  flex-direction: column;
  min-height: 100%;
  margin: calc(var(--layout-content-padding) * -1);
  background-color: var(--color-bg-page);
}

.project-header {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  min-height: 52px;
  padding: 0 var(--layout-content-padding);
  background-color: var(--color-bg-surface);
  border-bottom: 1px solid var(--color-border);
}

.back-link {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.back-link:hover {
  color: var(--color-text-primary);
}

.back-icon {
  transform: rotate(180deg);
}

.header-divider {
  width: 1px;
  height: 14px;
  background-color: var(--color-border);
}

.project-name {
  font-family: var(--font-family-display);
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.project-page {
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.header-action {
  margin-left: auto;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  padding: var(--space-1) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition: border-color var(--duration-fast) var(--ease-standard);
}

.header-action:hover {
  color: var(--color-text-primary);
  border-color: var(--color-border-strong);
}

.project-nav {
  display: flex;
  gap: var(--space-5);
  padding: 0 var(--layout-content-padding);
  overflow-x: auto;
  background-color: var(--color-bg-surface);
  border-bottom: 1px solid var(--color-border);
}

.project-tab {
  position: relative;
  flex-shrink: 0;
  padding: var(--space-3) 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
  white-space: nowrap;
  transition: color var(--duration-fast) var(--ease-standard);
}

.project-tab:hover {
  color: var(--color-text-primary);
}

.project-tab.is-active {
  color: var(--color-text-primary);
  font-weight: var(--font-weight-medium);
}

.project-tab.is-active::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 1px;
  background-color: var(--color-text-primary);
}

.project-content {
  flex: 1;
  padding: var(--layout-content-padding);
}
</style>
