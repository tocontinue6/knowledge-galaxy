<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { fetchDashboardSummary } from '@/api/dashboard'
import { isApiError } from '@/request/error'
import type { DashboardSummary } from '@/types/dashboard'
import { formatDateTime } from '@/utils/format'
import { useSessionStore } from '@/stores/session'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import ProjectStatusTag from '@/components/project/ProjectStatusTag.vue'
import NavIcon from '@/components/layout/NavIcon.vue'

const router = useRouter()
const session = useSessionStore()

const loading = ref(true)
const errorMessage = ref('')
const summary = ref<DashboardSummary | null>(null)

const userName = computed(() => session.user?.displayName || '研究者')
const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '夜深了'
  if (hour < 12) return '早上好'
  if (hour < 18) return '下午好'
  return '晚上好'
})

const metrics = computed(() => {
  const data = summary.value
  if (!data) {
    return []
  }
  return [
    { label: '科研项目', value: data.projectCount, hint: '在研与归档' },
    { label: '文献', value: data.paperCount, hint: '已入库' },
    { label: '知识条目', value: data.knowledgeCount, hint: '累计沉淀' },
  ]
})

const isEmpty = computed(() => {
  const data = summary.value
  if (!data) {
    return false
  }
  return (
    data.projectCount === 0 &&
    data.paperCount === 0 &&
    data.knowledgeCount === 0 &&
    data.recentProjects.length === 0 &&
    data.pendingTasks.length === 0
  )
})

/** 上次阅读完成度：已读页码 / 总页数；总页数缺失时按 0% 展示 */
const lastReadingPercent = computed(() => {
  const item = summary.value?.lastReading
  if (!item || !item.pageCount || item.pageCount <= 0) {
    return 0
  }
  return Math.min(100, Math.round((item.lastReadPage / item.pageCount) * 100))
})

const quickLinks = [
  { label: '项目管理', description: '进入项目查看与管理项目文献', to: '/projects', icon: 'projects' as const },
  { label: '知识图谱', description: '按单篇论文查看四大板块知识结构', to: '/graph', icon: 'graph' as const },
  { label: '科研空白', description: '基于证据发现研究方向', to: '/insights', icon: 'insight' as const },
  { label: '科研助手', description: '带引用证据的项目问答', to: '/assistant', icon: 'assistant' as const },
]

async function loadSummary(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    summary.value = await fetchDashboardSummary()
  } catch (error) {
    summary.value = null
    errorMessage.value = isApiError(error) && error.message ? error.message : '加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

function openProject(id: number): void {
  void router.push({ name: 'project-literature', params: { id } })
}

onMounted(loadSummary)
</script>

<template>
  <StateWrapper :loading="loading" :error="errorMessage" :empty="isEmpty" @retry="loadSummary">
    <template #loading>
      <LoadingSkeleton :rows="5" />
    </template>
    <template #error>
      <ErrorState :message="errorMessage" @retry="loadSummary" />
    </template>
    <template #empty>
      <div class="empty-wrap">
        <EmptyState title="从第一个项目开始" description="创建项目、上传文献，知识图谱与科研空白会随知识积累自动生长" />
        <RouterLink to="/projects" class="primary-link">创建项目</RouterLink>
      </div>
    </template>

    <div v-if="summary" class="dashboard">
      <section class="hero">
        <div class="hero-text">
          <h2 class="hero-title">{{ greeting }}，{{ userName }}</h2>
          <p class="hero-desc">
            这里是你的科研工作台。项目文献、知识图谱与 AI 分析共用同一份证据链，
            让每一次结论都能回到原文。
          </p>
        </div>
        <div class="hero-actions">
          <RouterLink to="/projects" class="action-primary">
            <NavIcon name="plus" :size="15" />
            <span>新建项目</span>
          </RouterLink>
          <RouterLink to="/insights" class="action-ghost">
            <NavIcon name="spark" :size="15" />
            <span>分析科研空白</span>
          </RouterLink>
        </div>
      </section>

      <section class="metric-grid">
        <article v-for="metric in metrics" :key="metric.label" class="metric-card">
          <span class="metric-value">{{ metric.value }}</span>
          <span class="metric-label">{{ metric.label }}</span>
          <span class="metric-hint">{{ metric.hint }}</span>
        </article>
      </section>

      <div class="content-grid">
        <section class="panel">
          <header class="panel-header">
            <div>
              <p class="panel-eyebrow">Projects</p>
              <h3 class="panel-title">最近项目</h3>
            </div>
            <RouterLink to="/projects" class="panel-link">全部项目</RouterLink>
          </header>
          <div v-if="summary.recentProjects.length === 0" class="panel-empty">暂无项目</div>
          <button
            v-for="project in summary.recentProjects"
            :key="project.id"
            type="button"
            class="project-row"
            @click="openProject(project.id)"
          >
            <span class="project-name">{{ project.name }}</span>
            <span class="project-meta">
              <ProjectStatusTag :status="project.status" />
              <span class="project-time">{{ formatDateTime(project.updatedAt) }}</span>
            </span>
            <span class="project-arrow">→</span>
          </button>
        </section>

        <section class="panel">
          <header class="panel-header">
            <div>
              <p class="panel-eyebrow">Tasks</p>
              <h3 class="panel-title">待处理任务</h3>
            </div>
            <RouterLink to="/tasks" class="panel-link">任务中心</RouterLink>
          </header>
          <div
            v-if="
              summary.pendingTasks.length === 0 &&
              summary.pendingKnowledgeCount === 0 &&
              !summary.lastReading
            "
            class="panel-empty"
          >
            暂无待处理任务
          </div>
          <RouterLink
            v-if="summary.lastReading"
            :to="{
              name: 'literature-read',
              params: { paperId: summary.lastReading.paperId },
              query: {
                projectId: summary.lastReading.projectId,
                page: summary.lastReading.lastReadPage,
              },
            }"
            class="task-row task-link reading-row"
            title="继续上次阅读"
          >
            <span class="reading-main">
              <span class="reading-label">上次阅读</span>
              <span class="reading-title">{{ summary.lastReading.title || '未命名文献' }}</span>
            </span>
            <span class="reading-meta">
              <span class="reading-pages">
                第 {{ summary.lastReading.lastReadPage }} /
                {{ summary.lastReading.pageCount || '—' }} 页
              </span>
              <span class="reading-bar">
                <span class="reading-bar-fill" :style="{ width: `${lastReadingPercent}%` }"></span>
              </span>
              <span class="reading-percent">{{ lastReadingPercent }}%</span>
            </span>
          </RouterLink>
          <RouterLink
            v-if="summary.pendingKnowledgeCount > 0"
            to="/knowledge?reviewStatus=PENDING"
            class="task-row task-link"
          >
            <span class="task-title">待审核知识</span>
            <span class="task-count">{{ summary.pendingKnowledgeCount }} 条</span>
            <span class="task-status">待审核</span>
          </RouterLink>
          <div v-for="task in summary.pendingTasks" :key="task.id" class="task-row">
            <span class="task-title">{{ task.title }}</span>
            <span class="task-status">{{ task.status }}</span>
            <span class="task-time">{{ formatDateTime(task.createdAt) }}</span>
          </div>
        </section>

        <section class="panel quick-panel">
          <header class="panel-header">
            <div>
              <p class="panel-eyebrow">Explore</p>
              <h3 class="panel-title">研究入口</h3>
            </div>
          </header>
          <RouterLink v-for="link in quickLinks" :key="link.to" :to="link.to" class="quick-row">
            <span class="quick-icon"><NavIcon :name="link.icon" :size="17" /></span>
            <span class="quick-text">
              <span class="quick-label">{{ link.label }}</span>
              <span class="quick-desc">{{ link.description }}</span>
            </span>
            <span class="quick-arrow">→</span>
          </RouterLink>
        </section>
      </div>
    </div>
  </StateWrapper>
</template>

<style scoped>
.dashboard {
  max-width: var(--layout-content-max-width);
  padding-bottom: var(--space-8);
}

.empty-wrap {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-4);
  padding: var(--space-6);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.primary-link {
  padding: var(--space-2) var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-inverse);
  background-color: var(--color-primary);
  border-radius: var(--radius-md);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.primary-link:hover {
  color: var(--color-text-inverse);
  background-color: var(--color-primary-hover);
}

.hero {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-6);
  padding-bottom: var(--space-6);
  margin-bottom: var(--space-5);
  border-bottom: 1px solid var(--color-border);
}

.hero-text {
  max-width: 720px;
}

.hero-title {
  margin: 0 0 var(--space-3);
  font-family: var(--font-family-display);
  font-size: var(--font-size-display);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-tight);
  letter-spacing: -0.01em;
  color: var(--color-text-primary);
}

.hero-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.hero-actions {
  display: flex;
  flex-shrink: 0;
  gap: var(--space-2);
}

.action-primary,
.action-ghost {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-4);
  font-size: var(--font-size-sm);
  border-radius: var(--radius-md);
  border: 1px solid var(--color-primary);
  transition: background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.action-primary {
  color: var(--color-text-inverse);
  background-color: var(--color-primary);
}

.action-primary:hover {
  color: var(--color-text-inverse);
  background-color: var(--color-primary-hover);
}

.action-ghost {
  color: var(--color-primary);
  background-color: transparent;
}

.action-ghost:hover {
  background-color: var(--color-primary-soft);
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 0;
  margin-bottom: var(--space-5);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.metric-card {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: var(--space-5);
  border-right: 1px solid var(--color-border);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.metric-card:hover {
  background-color: var(--color-bg-subtle);
}

.metric-card:last-child {
  border-right: none;
}

.metric-value {
  font-family: var(--font-family-display);
  font-size: var(--font-size-2xl);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-tight);
  font-variant-numeric: tabular-nums;
  letter-spacing: -0.01em;
  color: var(--color-text-primary);
}

.metric-label {
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
}

.metric-hint {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.content-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.6fr) minmax(0, 1fr);
  gap: var(--space-4);
}

.panel {
  padding: var(--space-5);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.quick-panel {
  grid-column: 1 / -1;
}

.panel-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  padding-bottom: var(--space-2);
  margin-bottom: var(--space-2);
  border-bottom: 1px solid var(--color-border);
}

.panel-eyebrow {
  margin: 0 0 2px;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-2xs);
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.panel-title {
  margin: 0;
  font-family: var(--font-family-display);
  font-size: var(--font-size-3xl);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.panel-link {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.panel-link:hover {
  color: var(--color-text-primary);
}

.panel-empty {
  padding: var(--space-5) 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.project-row {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  width: 100%;
  padding: var(--space-3) var(--space-2);
  text-align: left;
  background: transparent;
  border: none;
  border-bottom: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.project-row:last-child {
  border-bottom: none;
}

.project-row:hover {
  background-color: var(--color-bg-hover);
}

.project-name {
  flex: 1;
  min-width: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.project-meta {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.project-time {
  font-family: var(--font-family-mono);
  font-size: 11px;
  color: var(--color-text-tertiary);
}

.project-arrow {
  color: var(--color-text-tertiary);
  transition: transform var(--duration-fast) var(--ease-out), color var(--duration-fast) var(--ease-standard);
}

.project-row:hover .project-arrow {
  color: var(--color-primary);
  transform: translateX(2px);
}

.task-row {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-2);
  border-bottom: 1px solid var(--color-border);
}

.task-row:last-child {
  border-bottom: none;
}

.task-link {
  color: inherit;
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.task-link:hover {
  background-color: var(--color-bg-hover);
}

.task-count {
  font-family: var(--font-family-mono);
  font-size: 11px;
  color: var(--color-text-secondary);
}

.reading-main {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  gap: 1px;
}

.reading-label {
  font-size: var(--font-size-2xs);
  letter-spacing: 0.08em;
  color: var(--color-text-tertiary);
}

.reading-title {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.reading-meta {
  display: flex;
  align-items: center;
  flex-shrink: 0;
  gap: var(--space-2);
}

.reading-pages {
  font-family: var(--font-family-mono);
  font-size: 11px;
  color: var(--color-text-secondary);
  white-space: nowrap;
}

.reading-bar {
  width: 64px;
  height: 4px;
  overflow: hidden;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-pill);
}

.reading-bar-fill {
  display: block;
  height: 100%;
  background-color: var(--color-primary);
  border-radius: var(--radius-pill);
}

.reading-percent {
  min-width: 32px;
  font-family: var(--font-family-mono);
  font-size: 11px;
  color: var(--color-text-secondary);
  text-align: right;
}

.task-title {
  flex: 1;
  min-width: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.task-status {
  font-family: var(--font-family-mono);
  font-size: var(--font-size-2xs);
  letter-spacing: 0.04em;
  color: var(--color-text-secondary);
  padding: 1px var(--space-2);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-pill);
}

.task-time {
  font-family: var(--font-family-mono);
  font-size: 10px;
  color: var(--color-text-tertiary);
}

.quick-panel {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-2);
}

.quick-panel .panel-header {
  grid-column: 1 / -1;
}

.quick-row {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition: border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    box-shadow var(--duration-fast) var(--ease-standard);
}

.quick-row:hover {
  border-color: var(--color-primary-light-5);
  background-color: var(--color-bg-surface);
  box-shadow: var(--shadow-sm);
}

.quick-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-radius: var(--radius-md);
}

.quick-text {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}

.quick-label {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.quick-desc {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.quick-arrow {
  color: var(--color-text-tertiary);
}

@media (max-width: 1180px) {
  .content-grid {
    grid-template-columns: 1fr;
  }

  .quick-panel {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 760px) {
  .hero {
    flex-direction: column;
    align-items: flex-start;
  }

  .hero-title {
    font-size: var(--font-size-2xl);
  }

  .metric-grid {
    grid-template-columns: 1fr;
  }

  .metric-card {
    border-top: 1px solid var(--color-border);
    border-right: none;
  }

  .metric-card:first-child {
    border-top: none;
  }

  .quick-panel {
    grid-template-columns: 1fr;
  }
}
</style>
