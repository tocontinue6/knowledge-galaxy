<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, RouterView, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useSessionStore } from '@/stores/session'
import { fetchUnreadNotificationCount } from '@/api/notification'
import NavIcon from '@/components/layout/NavIcon.vue'

type IconName =
  | 'dashboard'
  | 'projects'
  | 'literature'
  | 'knowledge'
  | 'graph'
  | 'insight'
  | 'assistant'
  | 'groups'
  | 'tasks'
  | 'explore'
  | 'notification'
  | 'settings'
  | 'research'
  | 'share'
  | 'report'
  | 'import'
  | 'path'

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
      { path: '/dashboard', label: '仪表盘', icon: 'dashboard' },
      { path: '/projects', label: '项目', icon: 'projects' },
      { path: '/literature', label: '文献', icon: 'literature' },
      { path: '/knowledge', label: '知识库', icon: 'knowledge' },
      { path: '/graph', label: '知识图谱', icon: 'graph' },
      { path: '/insights', label: '科研空白', icon: 'insight' },
      { path: '/learning-path', label: '学习路径', icon: 'path' },
    ],
  },
  {
    label: '协作',
    items: [
      { path: '/assistant', label: '科研助手', icon: 'assistant' },
      { path: '/groups', label: '科研小组', icon: 'groups' },
      { path: '/shared', label: '与我分享', icon: 'share' },
      { path: '/research', label: '科研资产', icon: 'research' },
      { path: '/reports', label: '分析报告', icon: 'report' },
      { path: '/import', label: '批量导入', icon: 'import' },
      { path: '/tasks', label: '任务中心', icon: 'tasks' },
    ],
  },
  {
    label: '发现',
    items: [
      { path: '/explore', label: '公开资源', icon: 'explore' },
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
  if (path.startsWith('/projects/') && path.includes('/literature')) {
    return '/literature'
  }
  if (path.startsWith('/projects/') && path.includes('/assistant')) {
    return '/assistant'
  }
  if (path.startsWith('/projects/') && path.includes('/research')) {
    return '/research'
  }
  if (path.startsWith('/projects/') && path.includes('/graph')) {
    return '/graph'
  }
  if (path.startsWith('/projects/') && path.includes('/insights')) {
    return '/insights'
  }
  if (path.startsWith('/projects/') && path.includes('/learning-path')) {
    return '/learning-path'
  }
  if (path.startsWith('/projects/') && path.includes('/import')) {
    return '/import'
  }
  if (path.startsWith('/projects/')) {
    return '/projects'
  }
  if (path.startsWith('/groups')) {
    return '/groups'
  }
  return path
})

const pageTitle = computed(() => route.meta.title ?? '科研工作台')
/** 项目工作台自带内边距与滚动容器，外层去掉留白避免左栏被裁切 */
const isFlushContent = computed(() => /^\/projects\/\d+/.test(route.path))
const userName = computed(() => session.user?.displayName || '未登录')
const userInitial = computed(() => (userName.value ? userName.value.slice(0, 1) : '未'))
const roleLabel = computed(() => {
  if (session.role === 'ADMIN') {
    return '管理员'
  }
  if (session.user?.mentorVerified) {
    return '导师'
  }
  if (session.role === 'USER') {
    return '科研用户'
  }
  return ''
})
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
  if (command === 'admin-config') {
    await router.push('/admin/config')
    return
  }
  if (command === 'admin-reports') {
    await router.push('/admin/reports')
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
    <aside class="sidebar">
      <RouterLink class="brand" to="/dashboard">
        <span class="brand-mark">KG</span>
        <span class="brand-text">
          <span class="brand-name">Knowledge Galaxy</span>
          <span class="brand-sub">AI Research OS</span>
        </span>
      </RouterLink>

      <div class="workspace-chip">
        <span class="workspace-dot"></span>
        <span class="workspace-text">个人科研空间</span>
        <span class="workspace-badge">{{ session.role === 'ADMIN' ? 'ADMIN' : 'PERSONAL' }}</span>
      </div>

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
        <el-dropdown trigger="click" placement="top-start" @command="handleUserCommand">
          <div class="user-card">
            <span class="user-avatar">{{ userInitial }}</span>
            <span class="user-meta">
              <span class="user-name">{{ userName }}</span>
              <span class="user-role">{{ roleLabel }}</span>
            </span>
            <span class="user-more">···</span>
          </div>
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
              <el-dropdown-item v-if="session.role === 'ADMIN'" command="admin-config">
                平台配置
              </el-dropdown-item>
              <el-dropdown-item v-if="session.role === 'ADMIN'" command="admin-reports">
                举报处理
              </el-dropdown-item>
              <el-dropdown-item command="notifications">通知中心</el-dropdown-item>
              <el-dropdown-item command="settings">个人设置</el-dropdown-item>
              <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
    </aside>

    <div class="workspace">
      <header class="topbar">
        <div class="topbar-title">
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
          <span class="topbar-user">{{ userName }}</span>
        </div>
      </header>
      <main class="content" :class="{ 'content-flush': isFlushContent }">
        <RouterView />
      </main>
    </div>
  </div>
</template>

<style scoped>
.main-layout {
  display: flex;
  height: 100%;
  background-color: var(--color-bg-page);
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
  background-color: var(--color-bg-ink);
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

.workspace-chip {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  margin: 0 var(--space-1) var(--space-5);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.workspace-dot {
  width: 6px;
  height: 6px;
  background-color: var(--color-text-primary);
  border-radius: 50%;
}

.workspace-text {
  flex: 1;
}

.workspace-badge {
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.06em;
  color: var(--color-text-tertiary);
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

.nav-item:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-hover);
}

.nav-item.is-active {
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
  font-weight: var(--font-weight-medium);
}

.nav-item.is-active::before {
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

.nav-label {
  flex: 1;
}

.nav-dot {
  width: 5px;
  height: 5px;
  background-color: var(--color-text-primary);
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
  background-color: var(--color-text-primary);
  border-radius: var(--radius-pill);
}

.sidebar-footer {
  margin-top: auto;
  padding-top: var(--space-5);
  border-top: 1px solid var(--color-border);
}

.user-card {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2);
  margin-top: var(--space-2);
  border-radius: var(--radius-md);
  cursor: pointer;
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.user-card:hover {
  background-color: var(--color-bg-hover);
}

.user-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: 50%;
}

.user-meta {
  display: flex;
  flex: 1;
  flex-direction: column;
  line-height: var(--line-height-tight);
  overflow: hidden;
}

.user-name {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.user-role {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.user-more {
  color: var(--color-text-tertiary);
  letter-spacing: 0.08em;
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

.topbar-title {
  display: flex;
  align-items: baseline;
  gap: var(--space-3);
  min-width: 0;
}

.topbar-eyebrow {
  font-family: var(--font-family-mono);
  font-size: 10px;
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
  color: var(--color-text-primary);
  background-color: var(--color-bg-surface);
  border-color: var(--color-border);
}

.icon-dot {
  position: absolute;
  top: 6px;
  right: 6px;
  width: 5px;
  height: 5px;
  background-color: var(--color-text-primary);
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
  font-size: 9px;
  color: var(--color-text-inverse);
  background-color: var(--color-text-primary);
  border-radius: var(--radius-pill);
}

.topbar-divider {
  width: 1px;
  height: 16px;
  margin: 0 var(--space-2);
  background-color: var(--color-border);
}

.topbar-user {
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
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

@media (max-width: 1080px) {
  .sidebar {
    width: 72px;
    padding: var(--space-4) var(--space-2);
  }

  .brand-text,
  .workspace-text,
  .workspace-badge,
  .nav-group-label,
  .nav-label,
  .user-meta,
  .user-more,
  .nav-dot {
    display: none;
  }

  .brand {
    justify-content: center;
    padding: 0;
  }

  .workspace-chip {
    justify-content: center;
    padding: var(--space-2) 0;
  }

  .nav-item {
    justify-content: center;
    padding: var(--space-3) 0;
  }

  .nav-item.is-active::before {
    left: -8px;
  }

  .user-card {
    justify-content: center;
  }

  .content {
    padding: var(--space-5);
  }

  .topbar {
    padding: 0 var(--space-5);
  }
}
</style>
