<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, RouterView, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useSessionStore } from '@/stores/session'
import { fetchUnreadNotificationCount } from '@/api/notification'
import NavIcon from '@/components/layout/NavIcon.vue'
import AssistantHost from '@/components/assistant/AssistantHost.vue'

type IconName =
  | 'dashboard'
  | 'projects'
  | 'literature'
  | 'knowledge'
  | 'graph'
  | 'insight'
  | 'assistant'
  | 'tasks'
  | 'notification'
  | 'settings'
  | 'report'

interface NavItem {
  path: string
  label: string
  icon: IconName
}

interface NavGroup {
  label: string
  items: NavItem[]
}

const NAV_GROUPS: NavGroup[] = [
  {
    label: '工作台',
    items: [
      { path: '/dashboard', label: '科研工作台', icon: 'dashboard' },
      { path: '/projects', label: '项目', icon: 'projects' },
      { path: '/graph', label: '知识图谱', icon: 'graph' },
      { path: '/insights', label: '科研空白', icon: 'insight' },
      { path: '/knowledge', label: '知识库', icon: 'knowledge' },
    ],
  },
  {
    label: '协作',
    items: [
      { path: '/assistant', label: '科研助手', icon: 'assistant' },
      { path: '/reports', label: '分析报告', icon: 'report' },
    ],
  },
]

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const unreadCount = ref(0)

async function loadUnreadCount(): Promise<void> {
  if (!session.isAuthenticated) {
    unreadCount.value = 0
    return
  }
  try {
    unreadCount.value = await fetchUnreadNotificationCount()
  } catch {
    unreadCount.value = 0
  }
}

onMounted(loadUnreadCount)
watch(() => route.path, loadUnreadCount)

/** 通知是跨页面产生的，窗口重新聚焦与定时轮询保证未读角标及时更新 */
let unreadTimer = 0
onMounted(() => {
  window.addEventListener('focus', loadUnreadCount)
  unreadTimer = window.setInterval(loadUnreadCount, 30000)
})
onBeforeUnmount(() => {
  window.removeEventListener('focus', loadUnreadCount)
  window.clearInterval(unreadTimer)
})

/** 项目工作台内也高亮对应的全局模块 */
const activePath = computed(() => {
  const path = route.path
  if (path.startsWith('/projects/') && path.includes('/knowledge')) {
    return '/knowledge'
  }
  if (path.startsWith('/projects/') && path.includes('/assistant')) {
    return '/assistant'
  }
  if (path.startsWith('/projects/') && path.includes('/graph')) {
    return '/graph'
  }
  if (path.startsWith('/projects/') && path.includes('/insights')) {
    return '/insights'
  }
  if (path.startsWith('/projects/')) {
    return '/projects'
  }
  return path
})

const pageTitle = computed(() => route.meta.title ?? '科研工作台')
/** 沉浸式页面（如阅读器）隐藏顶栏并由页面自行铺满，项目工作台保留内边距为 0 */
const isImmersive = computed(() => route.meta.immersive === true)
/** 页面已有主标题时不再在顶栏重复展示标题 */
const hideTopbarTitle = computed(() => route.meta.hideTopbarTitle === true)
/** 隐藏全局顶栏但保留左侧全局导航，用于科研助手等全高工作区 */
const hideTopbar = computed(() => route.meta.hideTopbar === true)
/** 顶栏面包屑：优先使用路由声明；未声明时统一为「工作台 › 当前页面」 */
const breadcrumbItems = computed<Array<{ label: string; to?: string }>>(() => {
  if (isImmersive.value || hideTopbarTitle.value) {
    return route.meta.breadcrumb ?? []
  }
  return (
    route.meta.breadcrumb ?? [
      { label: '工作台', to: '/dashboard' },
      { label: pageTitle.value },
    ]
  )
})
const isFlushContent = computed(
  () => isImmersive.value || hideTopbar.value || /^\/projects\/\d+/.test(route.path),
)

/** 窄屏与沉浸式阅读都折叠侧栏为图标栏，把横向空间让给正文 */
const compactViewport = ref(false)
const viewportQuery = window.matchMedia('(max-width: 1080px)')
function syncViewport(event: MediaQueryList | MediaQueryListEvent): void {
  compactViewport.value = event.matches
}
syncViewport(viewportQuery)
onMounted(() => viewportQuery.addEventListener('change', syncViewport))
onBeforeUnmount(() => viewportQuery.removeEventListener('change', syncViewport))
const sidebarCollapsed = computed(() => isImmersive.value || compactViewport.value)
const userName = computed(() => session.user?.displayName || '未登录')
const userInitial = computed(() => (userName.value ? userName.value.slice(0, 1) : '未'))
const isActive = (path: string): boolean =>
  activePath.value === path || activePath.value.startsWith(`${path}/`)

async function handleUserCommand(command: string): Promise<void> {
  if (command === 'profile') {
    if (session.user) {
      await router.push({ name: 'public-profile', params: { id: session.user.id } })
    }
    return
  }
  if (command === 'quota') {
    await router.push('/settings/quota')
    return
  }
  if (command === 'admin-quota') {
    await router.push('/admin/quotas')
    return
  }
  if (command === 'admin-model-catalog') {
    await router.push('/admin/model-catalog')
    return
  }
  if (command === 'admin-observability') {
    await router.push('/admin/observability')
    return
  }
  if (command === 'admin-users') {
    await router.push('/admin/users')
    return
  }
  if (command === 'admin-reports') {
    await router.push('/admin/reports')
    return
  }
  if (command === 'admin-graph-projection') {
    await router.push('/admin/graph-projection')
    return
  }
  if (command === 'settings') {
    await router.push('/settings/account')
    return
  }
  if (command === 'notifications') {
    await router.push('/notifications')
    return
  }
  if (command === 'logout') {
    await session.logout()
    ElMessage.success('已退出登录')
    await router.replace('/auth/login')
  }
}
</script>

<template>
  <div class="main-layout">
    <!-- 沉浸式阅读模式完全隐藏全局侧栏，把整窗宽度让给阅读器 -->
    <aside v-if="!isImmersive" class="sidebar" :class="{ 'is-collapsed': sidebarCollapsed }">
      <RouterLink class="brand" to="/dashboard">
        <span class="brand-mark">KG</span>
        <span class="brand-text">
          <span class="brand-name">Knowledge Galaxy</span>
          <span class="brand-sub">AI Research OS</span>
        </span>
      </RouterLink>



      <nav class="nav">
        <div v-for="group in NAV_GROUPS" :key="group.label" class="nav-group">
          <p class="nav-group-label">{{ group.label }}</p>
          <RouterLink
            v-for="item in group.items"
            :key="item.path"
            :to="item.path"
            class="nav-item"
            :class="{ 'is-active': isActive(item.path) }"
          >
            <NavIcon :name="item.icon" />
            <span class="nav-label">{{ item.label }}</span>
          </RouterLink>
        </div>
      </nav>

      <div class="sidebar-footer">
        <RouterLink
          to="/notifications"
          class="nav-item"
          :class="{ 'is-active': route.path.startsWith('/notifications') }"
        >
          <NavIcon name="notification" />
          <span class="nav-label">通知</span>
          <span v-if="unreadCount > 0" class="nav-badge">{{ unreadCount > 99 ? '99+' : unreadCount }}</span>
          <span v-else class="nav-dot"></span>
        </RouterLink>
        <RouterLink
          to="/settings/account"
          class="nav-item"
          :class="{ 'is-active': route.path.startsWith('/settings') }"
        >
          <NavIcon name="settings" />
          <span class="nav-label">设置</span>
        </RouterLink>
      </div>
    </aside>

    <div class="workspace">
      <header v-if="!isImmersive && !hideTopbar" class="topbar">
        <nav v-if="breadcrumbItems.length > 0" class="topbar-breadcrumb" aria-label="面包屑">
          <template v-for="(crumb, index) in breadcrumbItems" :key="crumb.label">
            <span v-if="index > 0" class="breadcrumb-sep" aria-hidden="true">›</span>
            <RouterLink
              v-if="crumb.to && index < breadcrumbItems.length - 1"
              :to="crumb.to"
              class="breadcrumb-link"
            >
              <svg
                v-if="index === 0"
                class="breadcrumb-home"
                viewBox="0 0 24 24"
                width="15"
                height="15"
                fill="none"
                stroke="currentColor"
                stroke-width="1.7"
                stroke-linejoin="round"
                aria-hidden="true"
              >
                <path d="M4 10.5 12 4l8 6.5V20a1 1 0 0 1-1 1h-4v-6H9v6H5a1 1 0 0 1-1-1z" />
              </svg>
              {{ crumb.label }}
            </RouterLink>
            <span v-else class="breadcrumb-current">{{ crumb.label }}</span>
          </template>
        </nav>
        <div v-else-if="!hideTopbarTitle" class="topbar-title">
          <span class="topbar-eyebrow">Workspace</span>
          <h1 class="topbar-heading">{{ pageTitle }}</h1>
        </div>
        <div class="topbar-actions">
          <RouterLink to="/notifications" class="icon-button" aria-label="通知中心">
            <NavIcon name="notification" :size="17" />
            <span v-if="unreadCount > 0" class="icon-badge">{{ unreadCount > 9 ? '9+' : unreadCount }}</span>
            <span v-else class="icon-dot"></span>
          </RouterLink>
          <span class="topbar-divider"></span>
          <el-dropdown trigger="click" placement="bottom-end" @command="handleUserCommand">
            <button type="button" class="topbar-user" aria-label="账户菜单">
              <span class="topbar-avatar">{{ userInitial }}</span>
              <span class="topbar-user-name">{{ userName }}</span>
              <span class="topbar-user-more">···</span>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile">我的科研主页</el-dropdown-item>
                <el-dropdown-item command="quota">AI 额度</el-dropdown-item>
                <el-dropdown-item v-if="session.role === 'ADMIN'" command="admin-quota">
                  额度管理
                </el-dropdown-item>
                <el-dropdown-item v-if="session.role === 'ADMIN'" command="admin-model-catalog">
                  模型目录
                </el-dropdown-item>
                <el-dropdown-item v-if="session.role === 'ADMIN'" command="admin-observability">
                  模型可观测性
                </el-dropdown-item>
                <el-dropdown-item v-if="session.role === 'ADMIN'" command="admin-users">
                  用户管理
                </el-dropdown-item>
                <el-dropdown-item v-if="session.role === 'ADMIN'" command="admin-reports">
                  举报处理
                </el-dropdown-item>
                <el-dropdown-item v-if="session.role === 'ADMIN'" command="admin-graph-projection">
                  图投影监控
                </el-dropdown-item>
                <el-dropdown-item command="notifications">通知中心</el-dropdown-item>
                <el-dropdown-item command="settings">个人设置</el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>
      <main class="content" :class="{ 'content-flush': isFlushContent }">
        <RouterView v-slot="{ Component }">
          <Transition name="page" mode="out-in">
            <component :is="Component" :key="route.path" />
          </Transition>
        </RouterView>
      </main>
    </div>
    <AssistantHost />
  </div>
</template>

<style scoped>
.main-layout {
  display: flex;
  height: 100%;
  background-color: var(--color-bg-page);
  background-image: radial-gradient(1200px 420px at 50% -160px, rgba(95, 141, 134, 0.09), transparent 70%);
  background-repeat: no-repeat;
}

.sidebar {
  display: flex;
  flex-direction: column;
  width: var(--layout-sidebar-width);
  flex-shrink: 0;
  padding: var(--space-5) var(--space-3) var(--space-4);
  background-color: var(--color-bg-surface);
  border-right: 1px solid var(--color-border);
  overflow-y: auto;
}

.brand {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: 0 var(--space-2);
  margin-bottom: var(--space-5);
  color: var(--color-text-primary);
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  font-family: var(--font-family-display);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  letter-spacing: 0.04em;
  color: var(--color-text-inverse);
  background-color: var(--color-primary);
  border-radius: var(--radius-md);
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: var(--line-height-tight);
}

.brand-name {
  font-family: var(--font-family-display);
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  letter-spacing: 0.01em;
}

.brand-sub {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

.nav {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
}

.nav-group-label {
  margin: 0 0 var(--space-2);
  padding-left: var(--space-3);
  font-size: 11px;
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.12em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.nav-item {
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

.nav-item:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-hover);
}

.nav-item.is-active {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  font-weight: var(--font-weight-medium);
}

.nav-label {
  flex: 1;
}

.nav-dot {
  width: 5px;
  height: 5px;
  background-color: var(--color-primary);
  border-radius: 50%;
}

.nav-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  font-family: var(--font-family-mono);
  font-size: 10px;
  color: var(--color-text-inverse);
  background-color: var(--color-primary);
  border-radius: var(--radius-pill);
}

.sidebar-footer {
  margin-top: auto;
  padding-top: var(--space-5);
  border-top: 1px solid var(--color-border);
}

.workspace {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}

.topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  height: var(--layout-header-height);
  padding: 0 var(--layout-content-padding);
  background-color: var(--color-bg-page);
  border-bottom: 1px solid var(--color-border);
}

.topbar-breadcrumb {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: var(--font-size-base);
  color: var(--color-text-tertiary);
}

.topbar-breadcrumb .breadcrumb-link {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--color-text-secondary);
  text-decoration: none;
  transition: color var(--duration-fast) var(--ease-standard);
}

.topbar-breadcrumb .breadcrumb-link:hover {
  color: var(--color-primary);
}

.topbar-breadcrumb .breadcrumb-home {
  flex: none;
}

.topbar-breadcrumb .breadcrumb-current {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.topbar-title {
  display: flex;
  align-items: baseline;
  gap: var(--space-3);
  min-width: 0;
}

.topbar-eyebrow {
  font-family: var(--font-family-mono);
  font-size: var(--font-size-2xs);
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.topbar-heading {
  margin: 0;
  font-family: var(--font-family-display);
  font-size: var(--font-size-xl);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.topbar-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  /* 顶栏无标题/面包屑时也保持在右上角 */
  margin-left: auto;
}

.icon-button {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  color: var(--color-text-secondary);
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  transition: background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.icon-button:hover {
  color: var(--color-primary);
  background-color: var(--color-bg-hover);
  border-color: var(--color-primary-light-5);
}

.icon-dot {
  position: absolute;
  top: 6px;
  right: 6px;
  width: 5px;
  height: 5px;
  background-color: var(--color-primary);
  border-radius: 50%;
}

.icon-badge {
  position: absolute;
  top: 2px;
  right: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  font-family: var(--font-family-mono);
  font-size: 10px;
  color: var(--color-text-inverse);
  background-color: var(--color-primary);
  border-radius: var(--radius-pill);
}

.topbar-divider {
  width: 1px;
  height: 16px;
  margin: 0 var(--space-2);
  background-color: var(--color-border);
}

.topbar-user {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 8px;
  font-family: inherit;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: 1px solid transparent;
  border-radius: var(--radius-pill);
  transition:
    color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.topbar-user:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-hover);
  border-color: var(--color-border);
}

.topbar-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: 50%;
}

.topbar-user-more {
  letter-spacing: 0.08em;
  color: var(--color-text-tertiary);
}

.content {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: var(--layout-content-padding);
}

/* 项目工作台：外层不再留白，滚动由页面内部管理 */
.content-flush {
  padding: 0;
  overflow: hidden;
}

/* 窄屏与沉浸式阅读：侧栏折叠为图标栏，只保留图标与选中态 */
.sidebar.is-collapsed {
  width: 72px;
  padding: var(--space-4) var(--space-2);
}

.sidebar.is-collapsed .brand-text,
.sidebar.is-collapsed .nav-group-label,
.sidebar.is-collapsed .nav-label,
.sidebar.is-collapsed .nav-dot {
  display: none;
}

.sidebar.is-collapsed .brand {
  justify-content: center;
  padding: 0;
}

.sidebar.is-collapsed .nav-item {
  justify-content: center;
  padding: var(--space-3) 0;
}

@media (max-width: 1080px) {
  .content {
    padding: var(--space-5);
  }

  /* 沉浸式阅读与项目工作台在窄屏下同样取消留白，保证阅读器铺满整宽 */
  .content.content-flush {
    padding: 0;
  }

  .topbar {
    padding: 0 var(--space-5);
  }
}

/* 页面切换：淡入 + 4px 上移，克制且不打断阅读 */
.page-enter-active,
.page-leave-active {
  transition:
    opacity var(--duration-base) var(--ease-out),
    transform var(--duration-base) var(--ease-out);
}

.page-enter-from {
  opacity: 0;
  transform: translateY(4px);
}

.page-leave-to {
  opacity: 0;
}
</style>
