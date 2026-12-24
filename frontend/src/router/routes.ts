import type { RouteRecordRaw } from 'vue-router'

declare module 'vue-router' {
  interface RouteMeta {
    /** 页面标题，用于 document.title 与顶栏展示 */
    title: string
    /** 无需登录即可访问 */
    public?: boolean
    /** 进入前需要校验项目归属（切片 2 实现） */
    requiresProject?: boolean
    /** 仅系统管理员可访问 */
    requiresAdmin?: boolean
    /** 沉浸式页面：隐藏顶栏与内容留白，由页面自行铺满工作区 */
    immersive?: boolean
    /** 页面自带主标题时隐藏顶栏标题，避免重复 */
    hideTopbarTitle?: boolean
    /** 隐藏全局顶栏并取消内容留白（保留左侧全局导航），用于科研助手等全高沉浸式工作区 */
    hideTopbar?: boolean
    /** 顶栏面包屑：有值时顶栏展示面包屑并替代页面标题 */
    breadcrumb?: Array<{ label: string; to?: string }>
  }
}

/** 路由表：路径与 MVP_PLAN §1.3 页面矩阵一致 */
export const routes: RouteRecordRaw[] = [
  { path: '/', redirect: '/dashboard' },
  {
    path: '/startup',
    name: 'startup-experience',
    component: () => import('@/views/startup/StartupExperienceView.vue'),
    meta: { title: '启动体验', public: true },
  },
  {
    path: '/auth',
    component: () => import('@/layouts/AuthLayout.vue'),
    children: [
      { path: '', redirect: '/auth/login' },
      {
        path: 'login',
        name: 'auth-login',
        component: () => import('@/views/auth/LoginView.vue'),
        meta: { title: '登录', public: true },
      },
      {
        path: 'register',
        name: 'auth-register',
        component: () => import('@/views/auth/RegisterView.vue'),
        meta: { title: '注册', public: true },
      },
      {
        path: 'forgot-password',
        name: 'auth-forgot-password',
        component: () => import('@/views/auth/ForgotPasswordView.vue'),
        meta: { title: '找回密码', public: true },
      },
      {
        path: 'zotero/callback',
        name: 'auth-zotero-callback',
        component: () => import('@/views/auth/ZoteroCallbackView.vue'),
        meta: { title: 'Zotero 登录', public: true },
      },
      {
        path: 'oauth/callback',
        name: 'auth-oauth-callback',
        component: () => import('@/views/auth/ZoteroCallbackView.vue'),
        meta: { title: '第三方登录', public: true },
      },
    ],
  },
  {
    path: '/',
    component: () => import('@/layouts/MainLayout.vue'),
    children: [
      {
        path: 'dashboard',
        name: 'dashboard',
        component: () => import('@/views/dashboard/DashboardView.vue'),
        meta: { title: '科研工作台', hideTopbarTitle: true },
      },
      {
        path: 'projects',
        name: 'projects',
        component: () => import('@/views/projects/ProjectListView.vue'),
        meta: { title: '项目' },
      },
      {
        path: 'literature',
        name: 'literature',
        component: () => import('@/views/literature/LiteratureListView.vue'),
        meta: { title: '文献总览' },
      },
      {
        path: 'literature/:paperId/read',
        name: 'literature-read',
        component: () => import('@/views/literature/PaperReaderView.vue'),
        meta: { title: '文献阅读', immersive: true },
      },
      {
        path: 'literature/:paperId',
        name: 'literature-detail',
        component: () => import('@/views/literature/PaperDetailView.vue'),
        meta: {
          title: '文献详情',
          breadcrumb: [
            { label: '工作台', to: '/dashboard' },
            { label: '文献总览', to: '/literature' },
            { label: '文献详情' },
          ],
        },
      },
      {
        path: 'knowledge',
        name: 'knowledge',
        component: () => import('@/views/knowledge/KnowledgeListView.vue'),
        meta: { title: '知识库' },
      },
      {
        path: 'knowledge/:id',
        name: 'knowledge-detail',
        component: () => import('@/views/knowledge/KnowledgeDetailView.vue'),
        meta: {
          title: '知识详情',
          breadcrumb: [
            { label: '工作台', to: '/dashboard' },
            { label: '知识库', to: '/knowledge' },
            { label: '知识详情' },
          ],
        },
      },
      {
        path: 'graph',
        name: 'knowledge-graph',
        component: () => import('@/views/knowledge/PaperKnowledgeGraphView.vue'),
        meta: { title: '知识图谱' },
      },
      {
        path: 'joint-reading',
        name: 'joint-reading',
        component: () => import('@/views/knowledge/JointReadingView.vue'),
        meta: { title: '多篇论文联合阅读', immersive: true },
      },
      {
        path: 'insights',
        name: 'research-gaps',
        component: () => import('@/views/insight/ResearchGapView.vue'),
        meta: { title: '科研空白' },
      },
      {
        path: 'reports',
        name: 'reports',
        component: () => import('@/views/reports/ReportListView.vue'),
        meta: { title: '分析报告' },
      },
      {
        path: 'reports/:id',
        name: 'report-detail',
        component: () => import('@/views/reports/ReportDetailView.vue'),
        meta: {
          title: '报告详情',
          breadcrumb: [
            { label: '工作台', to: '/dashboard' },
            { label: '分析报告', to: '/reports' },
            { label: '报告详情' },
          ],
        },
      },
      {
        path: 'assistant',
        name: 'assistant',
        component: () => import('@/views/assistant/AssistantView.vue'),
        meta: { title: '科研助手', hideTopbar: true },
      },
      {
        path: 'assistant/:conversationId',
        name: 'assistant-conversation',
        component: () => import('@/views/assistant/AssistantView.vue'),
        meta: {
          title: '对话',
          hideTopbar: true,
          breadcrumb: [
            { label: '工作台', to: '/dashboard' },
            { label: '科研助手', to: '/assistant' },
            { label: '对话' },
          ],
        },
      },
      {
        path: 'notifications',
        name: 'notifications',
        component: () => import('@/views/notifications/NotificationListView.vue'),
        meta: { title: '通知中心' },
      },
      {
        path: 'export',
        name: 'export',
        component: () => import('@/views/export/ProjectExportView.vue'),
        meta: { title: '数据导出' },
      },
      {
        path: 'u/:id',
        name: 'public-profile',
        component: () => import('@/views/profile/PublicProfileView.vue'),
        meta: { title: '科研主页' },
      },
      {
        path: 'settings/quota',
        name: 'settings-quota',
        component: () => import('@/views/settings/MyQuotaView.vue'),
        meta: {
          title: 'AI 额度',
          breadcrumb: [
            { label: '工作台', to: '/dashboard' },
            { label: '设置', to: '/settings/account' },
            { label: 'AI 设置', to: '/settings/ai' },
            { label: '额度用量' },
          ],
        },
      },
      {
        path: 'cashier/:orderNo',
        name: 'cashier',
        component: () => import('@/views/payment/CashierView.vue'),
        meta: { title: '套餐收银台' },
      },
      {
        path: 'admin/quotas',
        name: 'admin-quotas',
        component: () => import('@/views/admin/QuotaAdminView.vue'),
        meta: { title: '额度管理', requiresAdmin: true },
      },
      {
        path: 'admin/model-catalog',
        name: 'admin-model-catalog',
        component: () => import('@/views/admin/ModelCatalogView.vue'),
        meta: { title: '模型目录', requiresAdmin: true },
      },
      {
        path: 'admin/observability',
        name: 'admin-observability',
        component: () => import('@/views/admin/AdminObservabilityView.vue'),
        meta: { title: '模型可观测性', requiresAdmin: true },
      },
      {
        path: 'admin/users',
        name: 'admin-users',
        component: () => import('@/views/admin/UserAdminView.vue'),
        meta: { title: '用户管理', requiresAdmin: true },
      },
      {
        path: 'admin/reports',
        name: 'admin-reports',
        component: () => import('@/views/admin/ReportAdminView.vue'),
        meta: { title: '举报处理', requiresAdmin: true },
      },
      {
        path: 'admin/graph-projection',
        name: 'admin-graph-projection',
        component: () => import('@/views/admin/GraphProjectionView.vue'),
        meta: { title: '图投影监控', requiresAdmin: true },
      },
      { path: 'settings', redirect: '/settings/account' },
      {
        path: 'settings/account',
        name: 'settings-account',
        component: () => import('@/views/settings/AccountView.vue'),
        meta: {
          title: '账户设置',
          breadcrumb: [
            { label: '工作台', to: '/dashboard' },
            { label: '设置', to: '/settings/account' },
            { label: '账户设置' },
          ],
        },
      },
      {
        path: 'settings/security',
        name: 'settings-security',
        component: () => import('@/views/settings/SecurityView.vue'),
        meta: {
          title: '安全设置',
          breadcrumb: [
            { label: '工作台', to: '/dashboard' },
            { label: '设置', to: '/settings/account' },
            { label: '安全设置' },
          ],
        },
      },
      {
        path: 'settings/ai',
        name: 'settings-ai',
        component: () => import('@/views/settings/AiSettingsView.vue'),
        meta: {
          title: 'AI 设置',
          breadcrumb: [
            { label: '工作台', to: '/dashboard' },
            { label: '设置', to: '/settings/account' },
            { label: 'AI 设置' },
          ],
        },
      },
      {
        path: 'settings/startup',
        name: 'settings-startup',
        component: () => import('@/views/settings/StartupSettingsView.vue'),
        meta: {
          title: '启动体验',
          breadcrumb: [
            { label: '工作台', to: '/dashboard' },
            { label: '设置', to: '/settings/account' },
            { label: '启动体验' },
          ],
        },
      },
      {
        path: 'settings/shortcuts',
        name: 'settings-shortcuts',
        component: () => import('@/views/settings/ShortcutSettingsView.vue'),
        meta: {
          title: '快捷键设置',
          breadcrumb: [
            { label: '工作台', to: '/dashboard' },
            { label: '设置', to: '/settings/account' },
            { label: '快捷键设置' },
          ],
        },
      },
      {
        path: 'settings/data',
        name: 'settings-data',
        component: () => import('@/views/settings/DataSettingsView.vue'),
        meta: {
          title: '数据设置',
          breadcrumb: [
            { label: '工作台', to: '/dashboard' },
            { label: '设置', to: '/settings/account' },
            { label: '数据设置' },
          ],
        },
      },
    ],
  },
  {
    path: '/projects/:id',
    component: () => import('@/layouts/ProjectLayout.vue'),
    children: [
      {
        path: '',
        redirect: (to) => ({ name: 'project-literature', params: { id: to.params.id } }),
      },
      {
        path: 'overview',
        name: 'project-overview',
        component: () => import('@/views/projects/detail/OverviewView.vue'),
        meta: { title: '项目概览', requiresProject: true },
      },
      {
        path: 'literature',
        name: 'project-literature',
        component: () => import('@/views/projects/detail/FilesView.vue'),
        meta: { title: '项目文献', requiresProject: true },
      },
      {
        path: 'knowledge',
        name: 'project-knowledge',
        component: () => import('@/views/projects/detail/KnowledgeView.vue'),
        meta: { title: '项目知识库', requiresProject: true },
      },
      {
        path: 'graph',
        name: 'project-graph',
        component: () => import('@/views/knowledge/PaperKnowledgeGraphView.vue'),
        meta: { title: '单篇论文图谱', requiresProject: true },
      },
      {
        path: 'insights',
        name: 'project-insights',
        component: () => import('@/views/insight/ResearchGapView.vue'),
        meta: { title: '项目科研空白', requiresProject: true },
      },
      {
        path: 'assistant',
        name: 'project-assistant',
        component: () => import('@/views/projects/detail/AssistantView.vue'),
        meta: { title: '项目对话', requiresProject: true },
      },
      {
        path: 'agent-runs',
        name: 'project-agent-runs',
        component: () => import('@/views/projects/detail/AgentRunsView.vue'),
        meta: { title: 'Agent 运行', requiresProject: true },
      },
      {
        path: 'settings',
        name: 'project-settings',
        component: () => import('@/views/projects/detail/SettingsView.vue'),
        meta: { title: '项目设置', requiresProject: true },
      },
    ],
  },
]
