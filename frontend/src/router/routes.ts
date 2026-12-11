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
  }
}

/** 路由表：路径与 MVP_PLAN §1.3 页面矩阵一致 */
export const routes: RouteRecordRaw[] = [
  { path: '/', redirect: '/dashboard' },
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
        meta: { title: '仪表盘' },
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
        meta: { title: '文献' },
      },
      {
        path: 'literature/:paperId/read',
        name: 'literature-read',
        component: () => import('@/views/literature/PaperReaderView.vue'),
        meta: { title: '文献阅读' },
      },
      {
        path: 'literature/:paperId',
        name: 'literature-detail',
        component: () => import('@/views/literature/PaperDetailView.vue'),
        meta: { title: '文献详情' },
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
        meta: { title: '知识详情' },
      },
      {
        path: 'graph',
        name: 'knowledge-graph',
        component: () => import('@/views/knowledge/KnowledgeGraphView.vue'),
        meta: { title: '知识图谱' },
      },
      {
        path: 'insights',
        name: 'research-gaps',
        component: () => import('@/views/insight/ResearchGapView.vue'),
        meta: { title: '科研空白' },
      },
      {
        path: 'learning-path',
        name: 'learning-path',
        component: () => import('@/views/learning/LearningPathView.vue'),
        meta: { title: '学习路径' },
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
        meta: { title: '报告详情' },
      },
      {
        path: 'import',
        name: 'import',
        component: () => import('@/views/import/ImportCenterView.vue'),
        meta: { title: '批量导入' },
      },
      {
        path: 'assistant',
        name: 'assistant',
        component: () => import('@/views/assistant/AssistantView.vue'),
        meta: { title: '对话助手' },
      },
      {
        path: 'assistant/:conversationId',
        name: 'assistant-conversation',
        component: () => import('@/views/assistant/ConversationView.vue'),
        meta: { title: '对话' },
      },
      {
        path: 'research',
        name: 'research',
        component: () => import('@/views/research/ResearchWorkspaceView.vue'),
        meta: { title: '科研资产' },
      },
      {
        path: 'groups',
        name: 'groups',
        component: () => import('@/views/groups/GroupDiscoverView.vue'),
        meta: { title: '科研小组' },
      },
      {
        path: 'groups/:id',
        name: 'group-detail',
        component: () => import('@/views/groups/GroupDetailView.vue'),
        meta: { title: '小组详情' },
      },
      {
        path: 'notifications',
        name: 'notifications',
        component: () => import('@/views/notifications/NotificationListView.vue'),
        meta: { title: '通知中心' },
      },
      {
        path: 'explore',
        name: 'explore',
        component: () => import('@/views/explore/PublicResourcesView.vue'),
        meta: { title: '公开资源' },
      },
      {
        path: 'export',
        name: 'export',
        component: () => import('@/views/export/ProjectExportView.vue'),
        meta: { title: '数据导出' },
      },
      {
        path: 'shared',
        name: 'shared',
        component: () => import('@/views/shared/SharedWithMeView.vue'),
        meta: { title: '与我分享' },
      },
      {
        path: 'shared/:shareId/graph',
        name: 'shared-graph',
        component: () => import('@/views/shared/SharedGraphView.vue'),
        meta: { title: '共享知识图谱' },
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
        meta: { title: 'AI 额度' },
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
        path: 'admin/config',
        name: 'admin-config',
        component: () => import('@/views/admin/PlatformConfigView.vue'),
        meta: { title: '平台配置', requiresAdmin: true },
      },
      {
        path: 'admin/reports',
        name: 'admin-reports',
        component: () => import('@/views/admin/ReportAdminView.vue'),
        meta: { title: '举报处理', requiresAdmin: true },
      },
      {
        path: 'tasks',
        name: 'tasks',
        component: () => import('@/views/tasks/TaskListView.vue'),
        meta: { title: '任务' },
      },
      {
        path: 'tasks/:id',
        name: 'task-detail',
        component: () => import('@/views/tasks/TaskDetailView.vue'),
        meta: { title: '任务详情' },
      },
      { path: 'settings', redirect: '/settings/account' },
      {
        path: 'settings/account',
        name: 'settings-account',
        component: () => import('@/views/settings/AccountView.vue'),
        meta: { title: '账户设置' },
      },
      {
        path: 'settings/security',
        name: 'settings-security',
        component: () => import('@/views/settings/SecurityView.vue'),
        meta: { title: '安全设置' },
      },
      {
        path: 'settings/ai',
        name: 'settings-ai',
        component: () => import('@/views/settings/AiSettingsView.vue'),
        meta: { title: 'AI 设置' },
      },
      {
        path: 'settings/data',
        name: 'settings-data',
        component: () => import('@/views/settings/DataSettingsView.vue'),
        meta: { title: '数据设置' },
      },
    ],
  },
  {
    path: '/projects/:id',
    component: () => import('@/layouts/ProjectLayout.vue'),
    children: [
      {
        path: '',
        redirect: (to) => ({ name: 'project-overview', params: { id: to.params.id } }),
      },
      {
        path: 'overview',
        name: 'project-overview',
        component: () => import('@/views/projects/detail/OverviewView.vue'),
        meta: { title: '项目概览', requiresProject: true },
      },
      {
        path: 'files',
        name: 'project-files',
        component: () => import('@/views/projects/detail/FilesView.vue'),
        meta: { title: '项目资料', requiresProject: true },
      },
      {
        path: 'literature',
        name: 'project-literature',
        component: () => import('@/views/projects/detail/LiteratureView.vue'),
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
        component: () => import('@/views/knowledge/KnowledgeGraphView.vue'),
        meta: { title: '项目知识图谱', requiresProject: true },
      },
      {
        path: 'insights',
        name: 'project-insights',
        component: () => import('@/views/insight/ResearchGapView.vue'),
        meta: { title: '项目科研空白', requiresProject: true },
      },
      {
        path: 'learning-path',
        name: 'project-learning-path',
        component: () => import('@/views/learning/LearningPathView.vue'),
        meta: { title: '项目学习路径', requiresProject: true },
      },
      {
        path: 'import',
        name: 'project-import',
        component: () => import('@/views/import/ImportCenterView.vue'),
        meta: { title: '项目批量导入', requiresProject: true },
      },
      {
        path: 'research',
        name: 'project-research',
        component: () => import('@/views/research/ResearchWorkspaceView.vue'),
        meta: { title: '项目科研资产', requiresProject: true },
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
