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

type ProjectNavIcon =
  | 'dashboard'
  | 'projects'
  | 'literature'
  | 'knowledge'
  | 'graph'
  | 'insight'
  | 'research'
  | 'assistant'
  | 'tasks'
  | 'settings'

interface ProjectNavItem {
  segment: string
  label: string
  icon: ProjectNavIcon
}

interface ProjectNavGroup {
  label: string
  items: ProjectNavItem[]
}

/** 项目内导航：按「资料 → 知识 → 协作」三段组织，设置单独沉底 */
const PROJECT_NAV_GROUPS: ProjectNavGroup[] = [
  {
    label: '工作区',
    items: [
      { segment: 'overview', label: '概览', icon: 'dashboard' },
      { segment: 'files', label: '资料', icon: 'projects' },
      { segment: 'literature', label: '文献', icon: 'literature' },
    ],
  },
  {
    label: '知识',
    items: [
      { segment: 'knowledge', label: '知识库', icon: 'knowledge' },
      { segment: 'graph', label: '知识图谱', icon: 'graph' },
      { segment: 'insights', label: '科研空白', icon: 'insight' },
    ],
  },
  {
    label: '协作',
    items: [
      { segment: 'research', label: '科研资产', icon: 'research' },
      { segment: 'assistant', label: '对话', icon: 'assistant' },
      { segment: 'agent-runs', label: 'Agent 运行', icon: 'tasks' },
    ],
  },
]

const route = useRoute()

const project = ref<Project | null>(null)
const loading = ref(true)
const errorMessage = ref('')
const stageRef = ref<HTMLElement | null>(null)

const projectId = computed(() => Number(route.params.id ?? 0))
const pageTitle = computed(() => route.meta.title)
const projectCode = computed(() => `P-${String(projectId.value).padStart(3, '0')}`)

/** 进入项目工作台先校验归属并载入项目，左栏展示名称与状态 */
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

/** 切换项目内页面时回到内容区顶部，左栏保持不动 */
watch(
  () => route.path,
  () => {
    stageRef.value?.scrollTo({ top: 0 })
  },
)

function menuIndex(segment: string): string {
  return `/projects/${projectId.value}/${segment}`
}

function isActive(segment: string): boolean {
  return route.path === menuIndex(segment)
}
</script>

<template>
  <div class="project-layout">
    <aside class="project-rail">
      <RouterLink class="rail-back" to="/projects">
        <NavIcon name="arrow" :size="14" class="back-icon" />
        <span class="rail-back-label">返回项目</span>
      </RouterLink>

      <div class="rail-identity">
        <template v-if="project">
          <span class="rail-eyebrow">Project Workspace</span>
          <h1 class="rail-project-name" :title="project.name">{{ project.name }}</h1>
          <div class="rail-project-meta">
            <ProjectStatusTag :status="project.status" />
            <span class="rail-project-code">{{ projectCode }}</span>
          </div>
        </template>
        <span v-else-if="loading" class="rail-project-name is-muted">项目加载中</span>
      </div>

      <nav v-if="!loading && !errorMessage" class="rail-nav" aria-label="项目导航">
        <div v-for="group in PROJECT_NAV_GROUPS" :key="group.label" class="rail-group">
          <p class="rail-group-label">{{ group.label }}</p>
          <RouterLink
            v-for="item in group.items"
            :key="item.segment"
            :to="menuIndex(item.segment)"
            class="rail-item"
            :class="{ 'is-active': isActive(item.segment) }"
            :aria-current="isActive(item.segment) ? 'page' : undefined"
          >
            <NavIcon :name="item.icon" :size="17" />
            <span class="rail-label">{{ item.label }}</span>
          </RouterLink>
        </div>
      </nav>

      <div class="rail-footer">
        <RouterLink
          :to="menuIndex('settings')"
          class="rail-item"
          :class="{ 'is-active': isActive('settings') }"
        >
          <NavIcon name="settings" :size="17" />
          <span class="rail-label">设置</span>
        </RouterLink>
      </div>
    </aside>

    <div ref="stageRef" class="project-stage">
      <div v-if="loading" class="project-content">
        <LoadingSkeleton :rows="4" />
      </div>
      <div v-else-if="errorMessage" class="project-content">
        <ErrorState :message="errorMessage" @retry="loadProject" />
      </div>
      <main v-else class="project-content" :aria-label="pageTitle">
        <RouterView />
      </main>
    </div>
  </div>
</template>

<style scoped>
.project-layout {
  display: flex;
  align-items: stretch;
  height: 100%;
  overflow: hidden;
  background-color: var(--color-bg-page);
}

/* 左栏：固定高度、独立滚动，页面内容不带动导航 */
.project-rail {
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  width: 244px;
  height: 100%;
  padding: var(--space-5) var(--space-3) var(--space-4);
  overflow-y: auto;
  background-color: var(--color-bg-surface);
  border-right: 1px solid var(--color-border);
}

.rail-back {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  padding: 0 var(--space-2);
  font-size: var(--font-size-xs);
  letter-spacing: 0.04em;
  color: var(--color-text-tertiary);
  transition: color var(--duration-fast) var(--ease-standard);
}

.rail-back:hover {
  color: var(--color-text-primary);
}

.back-icon {
  transform: rotate(180deg);
}

.rail-identity {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-4) var(--space-2) var(--space-5);
  border-bottom: 1px solid var(--color-border);
}

.rail-eyebrow {
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.rail-project-name {
  margin: 0;
  font-family: var(--font-family-display);
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-tight);
  color: var(--color-text-primary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.rail-project-name.is-muted {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-regular);
  color: var(--color-text-tertiary);
}

.rail-project-meta {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.rail-project-code {
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.06em;
  color: var(--color-text-tertiary);
}

.rail-nav {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  padding-top: var(--space-4);
}

.rail-group-label {
  margin: 0 0 var(--space-2);
  padding-left: var(--space-3);
  font-size: 10px;
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.rail-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-3);
  margin-bottom: 2px;
  border-radius: var(--radius-md);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  transition: background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.rail-item:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-hover);
}

.rail-item.is-active {
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
  font-weight: var(--font-weight-medium);
}

.rail-item.is-active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 50%;
  width: 2px;
  height: 16px;
  background-color: var(--color-text-primary);
  border-radius: var(--radius-pill);
  transform: translateY(-50%);
}

.rail-label {
  flex: 1;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.rail-footer {
  padding-top: var(--space-3);
  margin-top: var(--space-3);
  border-top: 1px solid var(--color-border);
}

.project-stage {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow-y: auto;
  overflow-x: hidden;
}

.project-content {
  flex: 1;
  min-height: 0;
  padding: var(--layout-content-padding);
}

/* 窄屏折叠为图标栏，保留导航可用性 */
@media (max-width: 1000px) {
  .project-rail {
    width: 76px;
    padding: var(--space-4) var(--space-2);
  }

  .rail-back {
    justify-content: center;
    padding: 0;
  }

  .rail-back-label,
  .rail-eyebrow,
  .rail-project-name,
  .rail-project-meta,
  .rail-group-label,
  .rail-label {
    display: none;
  }

  .rail-identity {
    align-items: center;
    padding: var(--space-4) 0;
  }

  .rail-nav {
    padding-top: var(--space-3);
  }

  .rail-item {
    justify-content: center;
    padding: var(--space-3) 0;
  }

  .rail-item.is-active::before {
    left: -8px;
  }

  .project-content {
    padding: var(--space-5);
  }
}
</style>
