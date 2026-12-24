<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { fetchDashboardSummary } from '@/api/dashboard'
import { useSessionStore } from '@/stores/session'
import { isApiError } from '@/request/error'
import type {
  DashboardImportantTaskItem,
  DashboardProjectDetailItem,
  DashboardReadingItem,
  DashboardReadingStats,
  DashboardSummary,
} from '@/types/dashboard'
import { formatDateTime } from '@/utils/format'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import ProjectStatusTag from '@/components/project/ProjectStatusTag.vue'
import NavIcon from '@/components/layout/NavIcon.vue'

type NavIconName = InstanceType<typeof NavIcon>['$props']['name']

const router = useRouter()
const session = useSessionStore()

const loading = ref(true)
const errorMessage = ref('')
const summary = ref<DashboardSummary | null>(null)
const resourceExpanded = ref(true)

const readingStats = computed<DashboardReadingStats>(
  () => summary.value?.readingStats ?? { unread: 0, reading: 0, read: 0, total: 0 },
)

const trendMax = computed(() => {
  const values = summary.value?.trends.projectAdds ?? []
  return Math.max(1, ...values)
})

const projectWeekAdds = computed(() =>
  (summary.value?.trends.projectAdds ?? []).reduce((sum, value) => sum + value, 0),
)

/** 资源分布图表的最大值，用于计算横向条形宽度 */
const resourceMax = computed(() => {
  const items = summary.value?.resourceDistribution ?? []
  return Math.max(1, ...items.map((item) => Math.max(item.paperCount, item.knowledgeCount)))
})

/** 待阅读文献跳转目标：优先选择未读文献最多的最近项目 */
const readingTargetProject = computed<DashboardProjectDetailItem | null>(() => {
  const details = summary.value?.recentProjectDetails ?? []
  return details.reduce<DashboardProjectDetailItem | null>((best, item) => {
    if (item.readingStats.unread <= 0) {
      return best
    }
    if (!best || item.readingStats.unread > best.readingStats.unread) {
      return item
    }
    return best
  }, null)
})

/** 最近访问项目默认最多展示 4 个，其余通过「查看全部项目」进入列表 */
const visibleRecentProjects = computed(() => (summary.value?.recentProjectDetails ?? []).slice(0, 4))

/** 需关注系统任务默认最多展示 3 个，避免卡片无限拉长 */
const visibleImportantTasks = computed(() => (summary.value?.importantTasks ?? []).slice(0, 3))

const hasUserTodos = computed(() => {
  const data = summary.value
  if (!data) {
    return false
  }
  return (
    data.pendingReadingCount > 0 ||
    data.pendingKnowledgeCount > 0 ||
    data.pendingRelationCount > 0 ||
    Boolean(data.lastReading)
  )
})

function resolveErrorMessage(error: unknown): string {
  return isApiError(error) && error.message ? error.message : '工作台数据加载失败，请稍后重试'
}

async function loadSummary(force = false): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    summary.value = await fetchDashboardSummary(force, session.user?.id ?? null)
  } catch (error) {
    summary.value = null
    errorMessage.value = resolveErrorMessage(error)
  } finally {
    loading.value = false
  }
}

function percent(part: number, total: number): number {
  if (!total || total <= 0) {
    return 0
  }
  return Math.min(100, Math.round((part / total) * 1000) / 10)
}

function trendBarStyle(value: number, max: number): Record<string, string> {
  const height = value > 0 ? Math.max(14, Math.round((value / max) * 100)) : 6
  return { height: `${height}%` }
}

function readingPercent(item: DashboardReadingItem | null): number {
  if (!item || !item.pageCount || item.pageCount <= 0) {
    return 0
  }
  return Math.min(100, Math.round((item.lastReadPage / item.pageCount) * 100))
}

/** 任务类型 → 业务图标与中文名称，同类业务保持统一图标 */
function taskTypeMeta(taskType: string): { label: string; icon: NavIconName } {
  switch (taskType) {
    case 'PARSE':
      return { label: 'PDF / GROBID 解析', icon: 'literature' }
    case 'SUMMARY':
      return { label: 'AI 文献摘要', icon: 'report' }
    case 'KNOWLEDGE':
      return { label: 'AI 知识抽取', icon: 'knowledge' }
    case 'PAPER_GRAPH':
      return { label: '单篇论文图谱构建', icon: 'graph' }
    case 'PROJECT_GRAPH_BUILD':
      return { label: '项目图谱构建', icon: 'graph' }
    case 'KNOWLEDGE_GRAPH':
      return { label: '知识图谱构建', icon: 'graph' }
    case 'EMBEDDING':
      return { label: 'Embedding 向量生成', icon: 'spark' }
    case 'ZOTERO_IMPORT':
      return { label: 'Zotero 文献导入', icon: 'import' }
    case 'ZOTERO_SYNC':
      return { label: 'Zotero 数据同步', icon: 'import' }
    case 'TRANSLATE':
      return { label: '文档翻译', icon: 'report' }
    case 'COLLECT_LINKS':
      return { label: '文献链接收集', icon: 'path' }
    case 'CROSS_PAPER_MATCH':
      return { label: '跨论文关联匹配', icon: 'graph' }
    case 'REFERENCE_ANALYSIS':
      return { label: '引用文献分析', icon: 'report' }
    case 'GRAPH_PROJECTION_BACKFILL':
      return { label: '图谱投影回填', icon: 'graph' }
    default:
      return { label: '后台任务', icon: 'tasks' }
  }
}

/** 任务状态 → 中文名称与语义色，全站保持统一状态语义 */
function taskStatusMeta(status: string): { label: string; tone: string } {
  switch (status) {
    case 'PENDING':
      return { label: '等待执行', tone: 'is-warning' }
    case 'RUNNING':
      return { label: '执行中', tone: 'is-info' }
    case 'COMPLETED':
      return { label: '已完成', tone: 'is-success' }
    case 'FAILED':
      return { label: '执行失败', tone: 'is-danger' }
    case 'CANCELLED':
      return { label: '已取消', tone: 'is-neutral' }
    default:
      return { label: status, tone: 'is-neutral' }
  }
}

/** 任务跳转：按任务类型落到对应业务处理页面，未归属项目时回到项目列表 */
function openTask(task: DashboardImportantTaskItem): void {
  const projectId = task.projectId
  if (!projectId) {
    void router.push('/projects')
    return
  }
  const base = `/projects/${projectId}`
  if (task.taskType === 'KNOWLEDGE') {
    void router.push(`${base}/knowledge`)
    return
  }
  if (
    task.taskType === 'PAPER_GRAPH' ||
    task.taskType === 'PROJECT_GRAPH_BUILD' ||
    task.taskType === 'KNOWLEDGE_GRAPH' ||
    task.taskType === 'CROSS_PAPER_MATCH' ||
    task.taskType === 'GRAPH_PROJECTION_BACKFILL'
  ) {
    void router.push(`${base}/graph`)
    return
  }
  void router.push(`${base}/literature`)
}

function openProject(projectId: number): void {
  void router.push({ name: 'project-literature', params: { id: projectId } })
}

function openResource(projectId: number): void {
  void router.push({ name: 'project-literature', params: { id: projectId } })
}

function goActiveProjects(): void {
  void router.push({ path: '/projects', query: { status: 'ACTIVE' } })
}

function goPendingReading(): void {
  const target = readingTargetProject.value
  if (target) {
    void router.push({
      name: 'project-literature',
      params: { id: target.id },
      query: { readingStatus: 'UNREAD' },
    })
    return
  }
  void router.push('/literature')
}

function goPendingKnowledge(): void {
  void router.push({ path: '/knowledge', query: { reviewStatus: 'PENDING' } })
}

function goPendingRelations(): void {
  void router.push('/graph')
}

function openLastReading(item: DashboardReadingItem): void {
  void router.push({
    name: 'literature-read',
    params: { paperId: item.paperId },
    query: { projectId: item.projectId, page: item.lastReadPage },
  })
}

function goImportLiterature(): void {
  const target = summary.value?.recentProjectDetails[0]
  if (target) {
    void router.push({
      name: 'project-literature',
      params: { id: target.id },
      query: { import: '1' },
    })
    return
  }
  void router.push('/projects')
}

onMounted(() => loadSummary())
</script>

<template>
  <section class="workbench">
    <header class="workbench-head">
      <div class="head-text">
        <p class="eyebrow">Research Workbench</p>
        <h2 class="page-title">科研工作台</h2>
        <p class="page-desc">管理项目、跟踪科研进展与处理待办事项</p>
      </div>
      <RouterLink to="/projects" class="primary-btn" data-feature="dashboard.create-project">
        <NavIcon name="plus" :size="15" />
        <span>新建项目</span>
      </RouterLink>
    </header>

    <div v-if="loading" class="state-card">
      <LoadingSkeleton :rows="6" />
    </div>
    <div v-else-if="errorMessage" class="state-card">
      <ErrorState :message="errorMessage" @retry="loadSummary(true)" />
    </div>

    <template v-else-if="summary">
      <!-- 核心统计卡片：真实业务指标 + 状态分布 / 真实近 7 天新增 -->
      <section class="metric-grid" aria-label="核心统计">
        <button
          type="button"
          class="metric-card"
          data-feature="dashboard.metric.active-projects"
          @click="goActiveProjects"
        >
          <div class="metric-top">
            <span class="metric-icon is-primary"><NavIcon name="projects" :size="17" /></span>
            <span class="metric-label">进行中的项目</span>
            <span class="metric-arrow" aria-hidden="true">→</span>
          </div>
          <div class="metric-value-row">
            <span class="metric-value">{{ summary.activeProjectCount }}</span>
            <span class="metric-unit">个</span>
          </div>
          <p class="metric-hint">
            共 {{ summary.activeProjectCount + summary.archivedProjectCount }} 个项目 · 已归档
            {{ summary.archivedProjectCount }}
          </p>
          <div class="metric-visual">
            <div class="mini-trend-head">
              <span>近 7 天新增</span>
              <strong>{{ projectWeekAdds }}</strong>
            </div>
            <div
              class="mini-bars"
              role="img"
              :aria-label="`近 7 天新增项目 ${projectWeekAdds} 个`"
            >
              <span
                v-for="(value, index) in summary.trends.projectAdds"
                :key="`project-trend-${index}`"
                class="mini-bar"
                :style="trendBarStyle(value, trendMax)"
                :title="`${summary.trends.dates[index]} 新增 ${value} 个项目`"
              ></span>
            </div>
          </div>
        </button>

        <button
          type="button"
          class="metric-card"
          data-feature="dashboard.metric.pending-reading"
          @click="goPendingReading"
        >
          <div class="metric-top">
            <span class="metric-icon is-info"><NavIcon name="literature" :size="17" /></span>
            <span class="metric-label">待阅读文献</span>
            <span class="metric-arrow" aria-hidden="true">→</span>
          </div>
          <div class="metric-value-row">
            <span class="metric-value">{{ summary.pendingReadingCount }}</span>
            <span class="metric-unit">篇</span>
          </div>
          <p class="metric-hint">
            未读 {{ readingStats.unread }} · 阅读中 {{ readingStats.reading }} · 已完成
            {{ readingStats.read }}
          </p>
          <div class="metric-visual">
            <div
              class="dist-bar"
              role="img"
              :aria-label="`文献阅读分布：未读 ${readingStats.unread}，阅读中 ${readingStats.reading}，已完成 ${readingStats.read}`"
            >
              <span
                v-if="readingStats.unread > 0"
                class="dist-seg is-neutral"
                :style="{ width: `${percent(readingStats.unread, readingStats.total)}%` }"
                :title="`未读 ${readingStats.unread} 篇`"
              ></span>
              <span
                v-if="readingStats.reading > 0"
                class="dist-seg is-info"
                :style="{ width: `${percent(readingStats.reading, readingStats.total)}%` }"
                :title="`阅读中 ${readingStats.reading} 篇`"
              ></span>
              <span
                v-if="readingStats.read > 0"
                class="dist-seg is-success"
                :style="{ width: `${percent(readingStats.read, readingStats.total)}%` }"
                :title="`已完成 ${readingStats.read} 篇`"
              ></span>
              <span v-if="readingStats.total === 0" class="dist-empty"></span>
            </div>
            <div class="dist-legend">
              <span class="legend-item"><i class="dot is-neutral"></i>未读</span>
              <span class="legend-item"><i class="dot is-info"></i>阅读中</span>
              <span class="legend-item"><i class="dot is-success"></i>已完成</span>
            </div>
          </div>
        </button>

        <button
          type="button"
          class="metric-card"
          data-feature="dashboard.metric.pending-knowledge"
          @click="goPendingKnowledge"
        >
          <div class="metric-top">
            <span class="metric-icon is-warning"><NavIcon name="tasks" :size="17" /></span>
            <span class="metric-label">待审核知识</span>
            <span class="metric-arrow" aria-hidden="true">→</span>
          </div>
          <div class="metric-value-row">
            <span class="metric-value">{{ summary.pendingKnowledgeCount }}</span>
            <span class="metric-unit">条</span>
          </div>
          <p class="metric-hint">
            已通过 {{ summary.knowledgeReviewStats.approved }} · 已驳回
            {{ summary.knowledgeReviewStats.rejected }}
          </p>
          <div class="metric-visual">
            <div
              class="dist-bar"
              role="img"
              :aria-label="`知识审核分布：待审核 ${summary.knowledgeReviewStats.pending}，已通过 ${summary.knowledgeReviewStats.approved}，已驳回 ${summary.knowledgeReviewStats.rejected}`"
            >
              <span
                v-if="summary.knowledgeReviewStats.pending > 0"
                class="dist-seg is-warning"
                :style="{
                  width: `${percent(summary.knowledgeReviewStats.pending, summary.knowledgeReviewStats.total)}%`,
                }"
                :title="`待审核 ${summary.knowledgeReviewStats.pending} 条`"
              ></span>
              <span
                v-if="summary.knowledgeReviewStats.approved > 0"
                class="dist-seg is-success"
                :style="{
                  width: `${percent(summary.knowledgeReviewStats.approved, summary.knowledgeReviewStats.total)}%`,
                }"
                :title="`已通过 ${summary.knowledgeReviewStats.approved} 条`"
              ></span>
              <span
                v-if="summary.knowledgeReviewStats.rejected > 0"
                class="dist-seg is-danger"
                :style="{
                  width: `${percent(summary.knowledgeReviewStats.rejected, summary.knowledgeReviewStats.total)}%`,
                }"
                :title="`已驳回 ${summary.knowledgeReviewStats.rejected} 条`"
              ></span>
              <span v-if="summary.knowledgeReviewStats.total === 0" class="dist-empty"></span>
            </div>
            <div class="dist-legend">
              <span class="legend-item"><i class="dot is-warning"></i>待审核</span>
              <span class="legend-item"><i class="dot is-success"></i>已通过</span>
              <span class="legend-item"><i class="dot is-danger"></i>已驳回</span>
            </div>
          </div>
        </button>
      </section>

      <!-- 快捷操作：复用现有路由与业务入口 -->
      <section class="quick-bar" aria-label="快捷操作">
        <span class="quick-label">快捷操作</span>
        <div class="quick-grid">
          <RouterLink to="/projects" class="quick-item" data-feature="dashboard.quick.create-project">
            <span class="quick-icon"><NavIcon name="plus" :size="16" /></span>
            <span>新建项目</span>
          </RouterLink>
          <button
            type="button"
            class="quick-item"
            data-feature="dashboard.quick.import-literature"
            @click="goImportLiterature"
          >
            <span class="quick-icon"><NavIcon name="import" :size="16" /></span>
            <span>导入文献</span>
          </button>
          <RouterLink to="/graph" class="quick-item" data-feature="dashboard.quick.graph">
            <span class="quick-icon"><NavIcon name="graph" :size="16" /></span>
            <span>查看知识图谱</span>
          </RouterLink>
          <RouterLink to="/assistant" class="quick-item" data-feature="dashboard.quick.assistant">
            <span class="quick-icon"><NavIcon name="assistant" :size="16" /></span>
            <span>打开科研助手</span>
          </RouterLink>
        </div>
      </section>

      <div
        v-if="
          summary.activeProjectCount === 0 &&
          summary.archivedProjectCount === 0 &&
          summary.paperCount === 0 &&
          summary.knowledgeCount === 0
        "
        class="empty-banner"
      >
        <EmptyState
          title="从第一个项目开始"
          description="创建项目并导入文献后，科研资源、阅读进度与待办事项会在这里自动汇总"
        />
        <RouterLink to="/projects" class="primary-btn">
          <NavIcon name="plus" :size="15" />
          <span>创建项目</span>
        </RouterLink>
      </div>

      <div class="main-grid">
        <!-- 最近访问的项目 -->
        <section class="panel" data-feature="dashboard.recent-projects">
          <header class="panel-header">
            <div>
              <p class="panel-eyebrow">Projects</p>
              <h3 class="panel-title">最近访问的项目</h3>
            </div>
            <span class="panel-count">共 {{ summary.recentProjectDetails.length }} 个</span>
          </header>

          <div class="panel-body">
          <div v-if="summary.recentProjectDetails.length === 0" class="panel-empty">
            <p>暂无项目，创建项目后即可在这里查看进度。</p>
            <RouterLink to="/projects" class="panel-empty-link">前往创建项目</RouterLink>
          </div>

          <div v-else class="project-list">
            <button
              v-for="project in visibleRecentProjects"
              :key="project.id"
              type="button"
              class="project-card"
              @click="openProject(project.id)"
            >
              <div class="project-top">
                <span class="project-name" :title="project.name">{{ project.name }}</span>
                <ProjectStatusTag :status="project.status" />
                <span class="project-time">{{ formatDateTime(project.updatedAt) }}</span>
              </div>

              <div class="project-metrics">
                <span class="project-metric">
                  <NavIcon name="literature" :size="14" />
                  文献 <strong>{{ project.paperCount }}</strong>
                </span>
                <span class="project-metric">
                  <NavIcon name="knowledge" :size="14" />
                  知识 <strong>{{ project.knowledgeCount }}</strong>
                </span>
                <span v-if="project.lastReading" class="project-last-title">
                  最近阅读：{{ project.lastReading.title || '未命名文献' }}
                </span>
              </div>

              <div class="project-reading">
                <div
                  class="dist-bar"
                  role="img"
                  :aria-label="`阅读分布：未读 ${project.readingStats.unread}，阅读中 ${project.readingStats.reading}，已完成 ${project.readingStats.read}`"
                >
                  <span
                    v-if="project.readingStats.unread > 0"
                    class="dist-seg is-neutral"
                    :style="{ width: `${percent(project.readingStats.unread, project.readingStats.total)}%` }"
                    :title="`未读 ${project.readingStats.unread} 篇`"
                  ></span>
                  <span
                    v-if="project.readingStats.reading > 0"
                    class="dist-seg is-info"
                    :style="{ width: `${percent(project.readingStats.reading, project.readingStats.total)}%` }"
                    :title="`阅读中 ${project.readingStats.reading} 篇`"
                  ></span>
                  <span
                    v-if="project.readingStats.read > 0"
                    class="dist-seg is-success"
                    :style="{ width: `${percent(project.readingStats.read, project.readingStats.total)}%` }"
                    :title="`已完成 ${project.readingStats.read} 篇`"
                  ></span>
                  <span v-if="project.readingStats.total === 0" class="dist-empty"></span>
                </div>
                <span class="project-reading-text">
                  未读 {{ project.readingStats.unread }} · 阅读中 {{ project.readingStats.reading }} ·
                  已完成 {{ project.readingStats.read }}
                </span>
              </div>

              <div v-if="project.lastReading" class="project-last-read">
                <span class="last-read-label">阅读进度</span>
                <span class="last-read-pages">
                  第 {{ project.lastReading.lastReadPage }} /
                  {{ project.lastReading.pageCount || '—' }} 页
                </span>
                <span class="inline-progress">
                  <span
                    class="inline-progress-fill"
                    :style="{ width: `${readingPercent(project.lastReading)}%` }"
                  ></span>
                </span>
                <span class="last-read-percent">{{ readingPercent(project.lastReading) }}%</span>
              </div>
              <p v-else class="project-no-reading">暂无阅读记录</p>
            </button>
          </div>
          </div>

          <footer class="panel-footer">
            <span class="panel-foot-note">
              <template v-if="summary.recentProjectDetails.length > visibleRecentProjects.length">
                已展示最近 {{ visibleRecentProjects.length }} 个，共
                {{ summary.recentProjectDetails.length }} 个项目
              </template>
              <template v-else>按最近访问时间排序</template>
            </span>
            <RouterLink to="/projects" class="panel-link">查看全部项目</RouterLink>
          </footer>
        </section>

        <!-- 待处理事项 -->
        <section class="panel" data-feature="dashboard.todos">
          <header class="panel-header">
            <div>
              <p class="panel-eyebrow">To-do</p>
              <h3 class="panel-title">待处理事项</h3>
            </div>
            <span class="panel-count">系统任务 {{ summary.taskStats.total }} 个</span>
          </header>

          <div class="panel-body">
          <div class="todo-group">
            <p class="group-title">
              <NavIcon name="check" :size="14" />
              用户待办
            </p>

            <template v-if="hasUserTodos">
              <button
                type="button"
                class="todo-row"
                data-feature="dashboard.todo.pending-reading"
                @click="goPendingReading"
              >
                <span class="todo-icon is-info"><NavIcon name="literature" :size="15" /></span>
                <span class="todo-main">
                  <span class="todo-title">待阅读文献</span>
                  <span class="todo-desc">未读 {{ summary.readingStats.unread }} 篇</span>
                </span>
                <span class="todo-count">{{ summary.pendingReadingCount }}</span>
                <span class="todo-arrow" aria-hidden="true">→</span>
              </button>

              <button
                type="button"
                class="todo-row"
                data-feature="dashboard.todo.pending-knowledge"
                @click="goPendingKnowledge"
              >
                <span class="todo-icon is-warning"><NavIcon name="tasks" :size="15" /></span>
                <span class="todo-main">
                  <span class="todo-title">待审核知识</span>
                  <span class="todo-desc">通过 {{ summary.knowledgeReviewStats.approved }} 条</span>
                </span>
                <span class="todo-count">{{ summary.pendingKnowledgeCount }}</span>
                <span class="todo-arrow" aria-hidden="true">→</span>
              </button>

              <button
                type="button"
                class="todo-row"
                data-feature="dashboard.todo.pending-relations"
                @click="goPendingRelations"
              >
                <span class="todo-icon is-primary"><NavIcon name="graph" :size="15" /></span>
                <span class="todo-main">
                  <span class="todo-title">待确认知识关系</span>
                  <span class="todo-desc">图谱中标记待确认的关系</span>
                </span>
                <span class="todo-count">{{ summary.pendingRelationCount }}</span>
                <span class="todo-arrow" aria-hidden="true">→</span>
              </button>

              <button
                v-if="summary.lastReading"
                type="button"
                class="todo-row"
                data-feature="dashboard.todo.continue-reading"
                @click="openLastReading(summary.lastReading)"
              >
                <span class="todo-icon is-info"><NavIcon name="clock" :size="15" /></span>
                <span class="todo-main">
                  <span class="todo-title">继续上次阅读</span>
                  <span class="todo-desc">
                    {{ summary.lastReading.title || '未命名文献' }} · 第
                    {{ summary.lastReading.lastReadPage }} /
                    {{ summary.lastReading.pageCount || '—' }} 页
                  </span>
                </span>
                <span class="todo-count">{{ readingPercent(summary.lastReading) }}%</span>
                <span class="todo-arrow" aria-hidden="true">→</span>
              </button>
            </template>
            <p v-else class="group-empty">当前没有需要处理的用户待办</p>

            <div class="dist-block">
              <div class="dist-head">
                <span>知识审核分布</span>
                <span class="dist-total">共 {{ summary.knowledgeReviewStats.total }} 条</span>
              </div>
              <div
                class="dist-bar"
                role="img"
                :aria-label="`知识审核分布：待审核 ${summary.knowledgeReviewStats.pending}，已通过 ${summary.knowledgeReviewStats.approved}，已驳回 ${summary.knowledgeReviewStats.rejected}`"
              >
                <span
                  v-if="summary.knowledgeReviewStats.pending > 0"
                  class="dist-seg is-warning"
                  :style="{
                    width: `${percent(summary.knowledgeReviewStats.pending, summary.knowledgeReviewStats.total)}%`,
                  }"
                  :title="`待审核 ${summary.knowledgeReviewStats.pending} 条`"
                ></span>
                <span
                  v-if="summary.knowledgeReviewStats.approved > 0"
                  class="dist-seg is-success"
                  :style="{
                    width: `${percent(summary.knowledgeReviewStats.approved, summary.knowledgeReviewStats.total)}%`,
                  }"
                  :title="`已通过 ${summary.knowledgeReviewStats.approved} 条`"
                ></span>
                <span
                  v-if="summary.knowledgeReviewStats.rejected > 0"
                  class="dist-seg is-danger"
                  :style="{
                    width: `${percent(summary.knowledgeReviewStats.rejected, summary.knowledgeReviewStats.total)}%`,
                  }"
                  :title="`已驳回 ${summary.knowledgeReviewStats.rejected} 条`"
                ></span>
                <span v-if="summary.knowledgeReviewStats.total === 0" class="dist-empty"></span>
              </div>
              <div class="dist-legend">
                <span class="legend-item">
                  <i class="dot is-warning"></i>待审核 {{ summary.knowledgeReviewStats.pending }}
                </span>
                <span class="legend-item">
                  <i class="dot is-success"></i>已通过 {{ summary.knowledgeReviewStats.approved }}
                </span>
                <span class="legend-item">
                  <i class="dot is-danger"></i>已驳回 {{ summary.knowledgeReviewStats.rejected }}
                </span>
              </div>
            </div>
          </div>

          <div class="todo-group">
            <p class="group-title">
              <NavIcon name="workflow" :size="14" />
              系统任务
            </p>

            <div class="dist-block">
              <div class="dist-head">
                <span>任务状态分布</span>
                <span class="dist-total">共 {{ summary.taskStats.total }} 个</span>
              </div>
              <div
                class="dist-bar"
                role="img"
                :aria-label="`任务状态分布：等待执行 ${summary.taskStats.pending}，执行中 ${summary.taskStats.running}，已完成 ${summary.taskStats.completed}，执行失败 ${summary.taskStats.failed}`"
              >
                <span
                  v-if="summary.taskStats.pending > 0"
                  class="dist-seg is-warning"
                  :style="{ width: `${percent(summary.taskStats.pending, summary.taskStats.total)}%` }"
                  :title="`等待执行 ${summary.taskStats.pending} 个`"
                ></span>
                <span
                  v-if="summary.taskStats.running > 0"
                  class="dist-seg is-info"
                  :style="{ width: `${percent(summary.taskStats.running, summary.taskStats.total)}%` }"
                  :title="`执行中 ${summary.taskStats.running} 个`"
                ></span>
                <span
                  v-if="summary.taskStats.completed > 0"
                  class="dist-seg is-success"
                  :style="{ width: `${percent(summary.taskStats.completed, summary.taskStats.total)}%` }"
                  :title="`已完成 ${summary.taskStats.completed} 个`"
                ></span>
                <span
                  v-if="summary.taskStats.failed > 0"
                  class="dist-seg is-danger"
                  :style="{ width: `${percent(summary.taskStats.failed, summary.taskStats.total)}%` }"
                  :title="`执行失败 ${summary.taskStats.failed} 个`"
                ></span>
                <span v-if="summary.taskStats.total === 0" class="dist-empty"></span>
              </div>
              <div class="dist-legend">
                <span class="legend-item">
                  <i class="dot is-warning"></i>等待执行 {{ summary.taskStats.pending }}
                </span>
                <span class="legend-item">
                  <i class="dot is-info"></i>执行中 {{ summary.taskStats.running }}
                </span>
                <span class="legend-item">
                  <i class="dot is-success"></i>已完成 {{ summary.taskStats.completed }}
                </span>
                <span class="legend-item">
                  <i class="dot is-danger"></i>执行失败 {{ summary.taskStats.failed }}
                </span>
              </div>
            </div>

            <div v-if="summary.importantTasks.length > 0" class="task-list">
              <button
                v-for="task in visibleImportantTasks"
                :key="task.id"
                type="button"
                class="task-row"
                data-feature="dashboard.system-task"
                @click="openTask(task)"
              >
                <span class="task-icon">
                  <NavIcon :name="taskTypeMeta(task.taskType).icon" :size="15" />
                </span>
                <span class="task-main">
                  <span class="task-title">
                    {{ taskTypeMeta(task.taskType).label }}
                    <template v-if="task.projectName"> · {{ task.projectName }}</template>
                  </span>
                  <span class="task-sub">
                    <template v-if="task.status === 'FAILED' && task.errorMessage">
                      {{ task.errorMessage }}
                    </template>
                    <template v-else-if="task.status === 'RUNNING'">
                      进度 {{ task.progress ?? 0 }}% · {{ formatDateTime(task.updatedAt) }}
                    </template>
                    <template v-else>{{ formatDateTime(task.createdAt) }}</template>
                  </span>
                </span>
                <span class="task-status" :class="taskStatusMeta(task.status).tone">
                  {{ taskStatusMeta(task.status).label }}
                </span>
              </button>
            </div>
            <p v-else class="group-empty">当前没有需要关注的系统任务</p>
          </div>
          </div>

          <footer class="panel-footer">
            <span class="panel-foot-note">
              <template v-if="summary.importantTasks.length > visibleImportantTasks.length">
                还有 {{ summary.importantTasks.length - visibleImportantTasks.length }} 个需关注任务
              </template>
              <template v-else>仅展示需要关注的系统任务</template>
            </span>
            <RouterLink to="/projects" class="panel-link">查看全部</RouterLink>
          </footer>
        </section>
      </div>

      <!-- 科研资源分布：横向条形图，点击项目进入对应项目 -->
      <section class="panel resource-panel" data-feature="dashboard.resource-distribution">
        <header class="panel-header resource-header">
          <div>
            <p class="panel-eyebrow">Resources</p>
            <h3 class="panel-title">科研资源分布</h3>
          </div>
          <div class="resource-head-side">
            <div class="dist-legend resource-legend">
              <span class="legend-item"><i class="dot is-primary"></i>文献数量</span>
              <span class="legend-item"><i class="dot is-knowledge"></i>知识数量</span>
            </div>
            <button
              type="button"
              class="collapse-btn"
              :aria-expanded="resourceExpanded"
              @click="resourceExpanded = !resourceExpanded"
            >
              {{ resourceExpanded ? '收起' : '展开' }}
            </button>
          </div>
        </header>

        <div v-show="resourceExpanded" class="resource-body">
          <div v-if="summary.resourceDistribution.length === 0" class="panel-empty">
            暂无项目资源数据
          </div>
          <div v-else class="resource-list">
            <button
              v-for="item in summary.resourceDistribution"
              :key="item.projectId"
              type="button"
              class="resource-row"
              :title="`${item.name}：文献 ${item.paperCount} 篇，知识 ${item.knowledgeCount} 条`"
              @click="openResource(item.projectId)"
            >
              <span class="resource-name" :title="item.name">{{ item.name }}</span>
              <span class="resource-bars">
                <span class="resource-bar-line">
                  <span class="resource-bar is-paper" :style="{ width: `${percent(item.paperCount, resourceMax)}%` }"></span>
                  <span class="resource-value">{{ item.paperCount }}</span>
                </span>
                <span class="resource-bar-line">
                  <span
                    class="resource-bar is-knowledge"
                    :style="{ width: `${percent(item.knowledgeCount, resourceMax)}%` }"
                  ></span>
                  <span class="resource-value">{{ item.knowledgeCount }}</span>
                </span>
              </span>
            </button>
          </div>
        </div>
      </section>
    </template>
  </section>
</template>

<style scoped>
.workbench {
  max-width: var(--layout-content-max-width);
  padding-bottom: var(--space-8);
}

.workbench-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-4);
  margin-bottom: var(--space-5);
}

.head-text {
  min-width: 0;
}

.eyebrow {
  margin: 0 0 2px;
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.page-title {
  margin: 0 0 var(--space-1);
  font-family: var(--font-family-display);
  font-size: var(--font-size-2xl);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-tight);
  color: var(--color-text-primary);
}

.page-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.primary-btn {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-inverse);
  background-color: var(--color-primary);
  border: 1px solid var(--color-primary);
  border-radius: var(--radius-md);
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.primary-btn:hover {
  color: var(--color-text-inverse);
  background-color: var(--color-primary-hover);
  border-color: var(--color-primary-hover);
}

.state-card {
  padding: var(--space-6);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

/* ---------- 核心统计卡片 ---------- */
.metric-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.metric-card {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-4);
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    box-shadow var(--duration-fast) var(--ease-standard);
}

.metric-card:hover {
  background-color: var(--color-bg-surface);
  border-color: var(--color-primary-light-5);
  box-shadow: var(--shadow-sm);
}

.metric-top {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
}

.metric-icon {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-radius: var(--radius-md);
}

.metric-icon.is-info {
  color: var(--color-chart-info);
  background-color: var(--color-bg-subtle);
}

.metric-icon.is-warning {
  color: var(--color-warning);
  background-color: var(--color-bg-subtle);
}

.metric-label {
  flex: 1;
  min-width: 0;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
}

.metric-arrow {
  color: var(--color-text-tertiary);
  transition:
    transform var(--duration-fast) var(--ease-out),
    color var(--duration-fast) var(--ease-standard);
}

.metric-card:hover .metric-arrow {
  color: var(--color-primary);
  transform: translateX(2px);
}

.metric-value-row {
  display: flex;
  align-items: baseline;
  gap: var(--space-1);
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

.metric-unit {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.metric-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.metric-visual {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin-top: auto;
  padding-top: var(--space-2);
}

.mini-trend-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.mini-trend-head strong {
  font-family: var(--font-family-mono);
  font-weight: var(--font-weight-medium);
  color: var(--color-primary);
}

.mini-bars {
  display: flex;
  align-items: flex-end;
  gap: 4px;
  height: 34px;
}

.mini-bar {
  flex: 1;
  min-width: 4px;
  background-color: var(--color-primary-light-7);
  border-radius: 2px 2px 0 0;
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.metric-card:hover .mini-bar {
  background-color: var(--color-primary-light-5);
}

/* ---------- 状态分布条 ---------- */
.dist-bar {
  display: flex;
  width: 100%;
  height: 6px;
  overflow: hidden;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-pill);
}

.dist-seg {
  display: block;
  height: 100%;
}

.dist-seg + .dist-seg {
  margin-left: 1px;
}

.dist-empty {
  display: block;
  width: 100%;
  height: 100%;
  background-color: var(--color-bg-subtle);
}

.dot.is-neutral,
.dist-seg.is-neutral {
  background-color: var(--color-chart-neutral);
}

.dot.is-info,
.dist-seg.is-info {
  background-color: var(--color-chart-info);
}

.dot.is-success,
.dist-seg.is-success {
  background-color: var(--color-success);
}

.dot.is-warning,
.dist-seg.is-warning {
  background-color: var(--color-warning);
}

.dot.is-danger,
.dist-seg.is-danger {
  background-color: var(--color-danger);
}

.dot.is-primary {
  background-color: var(--color-primary);
}

.dot.is-knowledge {
  background-color: var(--color-chart-knowledge);
}

.dist-legend {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 12px;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  white-space: nowrap;
}

.dot {
  display: inline-block;
  width: 7px;
  height: 7px;
  border-radius: 50%;
}

/* ---------- 快捷操作 ---------- */
.quick-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  margin-bottom: var(--space-6);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.quick-label {
  flex: none;
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-tertiary);
}

.quick-grid {
  display: flex;
  flex: 1;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.quick-item {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  padding: 6px var(--space-3);
  font-family: inherit;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.quick-item:hover {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.quick-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--color-primary);
}

.empty-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-4) var(--space-5);
  margin-bottom: var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

/* ---------- 主体双栏 ---------- */
.main-grid {
  display: grid;
  grid-template-columns: minmax(0, 3fr) minmax(0, 2fr);
  gap: var(--space-6);
  align-items: stretch;
  margin-bottom: var(--space-6);
}

.main-grid > .panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 420px;
}

.panel {
  min-width: 0;
  padding: var(--space-5);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.panel-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
}

.panel-count {
  flex: none;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
  white-space: nowrap;
}

.panel-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding-top: var(--space-3);
  margin-top: var(--space-3);
  border-top: 1px solid var(--color-border);
}

.panel-foot-note {
  min-width: 0;
  overflow: hidden;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.panel-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  padding-bottom: var(--space-3);
  margin-bottom: var(--space-3);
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
  flex: none;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.panel-link:hover {
  color: var(--color-primary);
}

.panel-empty {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-2);
  padding: var(--space-4) 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.panel-empty p {
  margin: 0;
}

.panel-empty-link {
  font-size: var(--font-size-xs);
  color: var(--color-primary);
}

/* ---------- 最近访问的项目 ---------- */
.project-list {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: var(--space-2);
}

.project-card {
  display: flex;
  flex: 1 0 auto;
  flex-direction: column;
  gap: var(--space-2);
  width: 100%;
  padding: var(--space-3) var(--space-4);
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.project-card:hover {
  background-color: var(--color-bg-subtle);
  border-color: var(--color-primary-light-5);
}

.project-top {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
}

.project-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.project-time {
  flex: none;
  font-family: var(--font-family-mono);
  font-size: 10px;
  color: var(--color-text-tertiary);
}

.project-metrics {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 14px;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.project-metric {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  white-space: nowrap;
}

.project-metric strong {
  font-family: var(--font-family-mono);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.project-last-title {
  min-width: 0;
  overflow: hidden;
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.project-reading {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.project-reading .dist-bar {
  flex: 1;
  max-width: 220px;
}

.project-reading-text {
  flex: none;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
  white-space: nowrap;
}

.project-last-read {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--font-size-2xs);
  color: var(--color-text-secondary);
}

.last-read-label {
  flex: none;
  color: var(--color-text-tertiary);
}

.last-read-pages {
  flex: none;
  font-family: var(--font-family-mono);
  color: var(--color-text-secondary);
}

.inline-progress {
  flex: 1;
  min-width: 40px;
  height: 4px;
  overflow: hidden;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-pill);
}

.inline-progress-fill {
  display: block;
  height: 100%;
  background-color: var(--color-primary);
  border-radius: var(--radius-pill);
}

.last-read-percent {
  flex: none;
  min-width: 30px;
  font-family: var(--font-family-mono);
  color: var(--color-text-secondary);
  text-align: right;
}

.project-no-reading {
  margin: 0;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

/* ---------- 待处理事项 ---------- */
.todo-group + .todo-group {
  padding-top: var(--space-4);
  margin-top: var(--space-4);
  border-top: 1px solid var(--color-border);
}

.group-title {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.04em;
  color: var(--color-text-secondary);
}

.group-empty {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.todo-row {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  width: 100%;
  padding: var(--space-2) var(--space-2);
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-md);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.todo-row:hover {
  background-color: var(--color-bg-subtle);
}

.todo-icon {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-radius: var(--radius-md);
}

.todo-icon.is-info {
  color: var(--color-chart-info);
  background-color: var(--color-bg-subtle);
}

.todo-icon.is-warning {
  color: var(--color-warning);
  background-color: var(--color-bg-subtle);
}

.todo-main {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.todo-title {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.todo-desc {
  overflow: hidden;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.todo-count {
  flex: none;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.todo-arrow {
  flex: none;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.todo-row:hover .todo-arrow {
  color: var(--color-primary);
}

.dist-block {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  margin-top: var(--space-2);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.dist-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: var(--font-size-2xs);
  color: var(--color-text-secondary);
}

.dist-total {
  font-family: var(--font-family-mono);
  color: var(--color-text-tertiary);
}

.task-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin-top: var(--space-2);
}

.task-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  padding: var(--space-2);
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-md);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.task-row:hover {
  background-color: var(--color-bg-subtle);
}

.task-icon {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-sm);
}

.task-main {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.task-title {
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.task-sub {
  overflow: hidden;
  font-size: 10px;
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.task-status {
  flex: none;
  padding: 1px var(--space-2);
  font-size: 10px;
  line-height: 16px;
  color: var(--color-text-inverse);
  white-space: nowrap;
  border-radius: var(--radius-pill);
}

.task-status.is-warning {
  background-color: var(--color-warning);
}

.task-status.is-info {
  background-color: var(--color-chart-info);
}

.task-status.is-success {
  background-color: var(--color-success);
}

.task-status.is-danger {
  background-color: var(--color-danger);
}

.task-status.is-neutral {
  background-color: var(--color-chart-neutral);
  color: var(--color-text-secondary);
}

/* ---------- 科研资源分布 ---------- */
.resource-header {
  align-items: center;
  margin-bottom: 0;
  border-bottom: none;
}

.resource-head-side {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
}

.resource-legend {
  color: var(--color-text-secondary);
}

.collapse-btn {
  flex: none;
  padding: 3px var(--space-3);
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition:
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.collapse-btn:hover {
  color: var(--color-primary);
  border-color: var(--color-primary-light-5);
}

.resource-body {
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
}

.resource-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.resource-row {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  width: 100%;
  padding: var(--space-2) var(--space-2);
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-md);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.resource-row:hover {
  background-color: var(--color-bg-subtle);
}

.resource-name {
  flex: none;
  width: 150px;
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.resource-bars {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.resource-bar-line {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
}

.resource-bar {
  display: block;
  flex: 0 0 auto;
  min-width: 2px;
  height: 7px;
  border-radius: var(--radius-pill);
  transition: width var(--duration-base) var(--ease-out);
}

.resource-bar.is-paper {
  background-color: var(--color-primary);
}

.resource-bar.is-knowledge {
  background-color: var(--color-chart-knowledge);
}

.resource-value {
  flex: none;
  min-width: 28px;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-2xs);
  color: var(--color-text-secondary);
}

@media (max-width: 1180px) {
  .main-grid {
    grid-template-columns: 1fr;
    align-items: start;
  }

  .main-grid > .panel {
    height: auto;
    min-height: 0;
  }
}

@media (max-width: 900px) {
  .metric-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 760px) {
  .workbench-head {
    flex-direction: column;
    align-items: flex-start;
  }

  .empty-banner {
    flex-direction: column;
    align-items: flex-start;
  }

  .project-reading {
    flex-direction: column;
    align-items: flex-start;
    gap: var(--space-1);
  }

  .project-reading .dist-bar {
    width: 100%;
    max-width: none;
  }

  .resource-row {
    flex-direction: column;
    align-items: stretch;
    gap: var(--space-2);
  }

  .resource-name {
    width: auto;
  }
}
</style>
