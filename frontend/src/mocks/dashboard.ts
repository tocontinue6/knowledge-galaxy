import type {
  DashboardImportantTaskItem,
  DashboardProjectDetailItem,
  DashboardReadingItem,
  DashboardReadingStats,
  DashboardResourceItem,
  DashboardSummary,
  DashboardTaskItem,
  DashboardTrendSeries,
} from '@/types/dashboard'
import {
  countActiveProjectsMock,
  listAllProjectsMock,
  listRecentProjectsMock,
} from './project'

/** 离线演示计数：与真实接口字段保持一致，仅用于未连接后端时的界面演示 */
const BASE_PAPER_COUNT = 18
const BASE_KNOWLEDGE_COUNT = 42
const BASE_PENDING_KNOWLEDGE_COUNT = 7
const BASE_RUNNING_TASK_COUNT = 2
const BASE_PENDING_RELATION_COUNT = 3

/** 初始待处理任务，时间格式与后端 LocalDateTime 序列化一致 */
function createInitialPendingTasks(): DashboardTaskItem[] {
  return [
    {
      id: 9001,
      title: 'PARSE #101',
      status: 'RUNNING',
      createdAt: '2026-12-03T02:15:00',
    },
    {
      id: 9002,
      title: 'SUMMARY #102',
      status: 'PENDING',
      createdAt: '2026-12-03T03:40:00',
    },
  ]
}

let pendingTasks: DashboardTaskItem[] = createInitialPendingTasks()

function buildReadingStats(unread: number, reading: number, read: number): DashboardReadingStats {
  return { unread, reading, read, total: unread + reading + read }
}

/** 近 7 天演示趋势（真实环境由后端按 created_at 聚合） */
function buildTrends(): DashboardTrendSeries {
  const dates: string[] = []
  const today = new Date()
  for (let i = 6; i >= 0; i--) {
    const day = new Date(today.getFullYear(), today.getMonth(), today.getDate() - i)
    dates.push(
      `${String(day.getMonth() + 1).padStart(2, '0')}-${String(day.getDate()).padStart(2, '0')}`,
    )
  }
  return {
    dates,
    projectAdds: [0, 1, 0, 0, 1, 0, 0],
    paperAdds: [1, 0, 2, 0, 1, 1, 0],
    knowledgeAdds: [2, 1, 0, 3, 1, 0, 2],
  }
}

/** 读取工作台概览：项目计数与最近项目取自项目 Mock，保证两处数据一致 */
export function getDashboardSummary(): DashboardSummary {
  const activeProjectCount = countActiveProjectsMock()
  const allProjects = listAllProjectsMock()
  const archivedProjectCount = allProjects.filter((project) => project.status === 'ARCHIVED').length
  const recentProjects = listRecentProjectsMock(5)

  const recentProjectDetails: DashboardProjectDetailItem[] = recentProjects.map((project, index) => {
    const readingStats = buildReadingStats(2 + index, 1, 3 + index)
    const lastReading: DashboardReadingItem | null =
      index === 0
        ? {
            paperId: 501,
            projectId: project.id,
            title: 'Attention Is All You Need',
            lastReadPage: 4,
            pageCount: 15,
            updatedAt: project.updatedAt,
          }
        : null
    return {
      ...project,
      paperCount: readingStats.total,
      knowledgeCount: 8 + index * 3,
      readingStats,
      lastReading,
    }
  })

  const resourceDistribution: DashboardResourceItem[] = allProjects.slice(0, 8).map((project, index) => ({
    projectId: project.id,
    name: project.name,
    paperCount: 6 + index * 2,
    knowledgeCount: 10 + index * 4,
  }))

  const importantTasks: DashboardImportantTaskItem[] = pendingTasks.map((task, index) => ({
    id: task.id,
    projectId: recentProjects[index % Math.max(recentProjects.length, 1)]?.id ?? null,
    projectName: recentProjects[index % Math.max(recentProjects.length, 1)]?.name ?? null,
    taskType: index === 0 ? 'PARSE' : 'SUMMARY',
    businessId: 101 + index,
    status: task.status,
    progress: task.status === 'RUNNING' ? 40 : 0,
    errorMessage: null,
    createdAt: task.createdAt,
    updatedAt: task.createdAt,
  }))

  return {
    projectCount: activeProjectCount,
    paperCount: BASE_PAPER_COUNT,
    knowledgeCount: BASE_KNOWLEDGE_COUNT,
    pendingKnowledgeCount: BASE_PENDING_KNOWLEDGE_COUNT,
    runningTaskCount: BASE_RUNNING_TASK_COUNT,
    recentProjects,
    pendingTasks: pendingTasks.map((task) => ({ ...task })),
    lastReading: recentProjectDetails[0]?.lastReading ?? null,
    activeProjectCount,
    archivedProjectCount,
    pendingReadingCount: 10,
    pendingRelationCount: BASE_PENDING_RELATION_COUNT,
    readingStats: buildReadingStats(10, 3, 5),
    knowledgeReviewStats: {
      pending: BASE_PENDING_KNOWLEDGE_COUNT,
      approved: 30,
      rejected: 5,
      total: 42,
    },
    taskStats: { pending: 1, running: 1, completed: 24, failed: 2, total: 28 },
    recentProjectDetails,
    resourceDistribution,
    trends: buildTrends(),
    importantTasks,
  }
}

/** 重置仪表盘 Mock 数据 */
export function resetDashboardMock(): void {
  pendingTasks = createInitialPendingTasks()
}
