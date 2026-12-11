import { raiseApiError, ResultCode } from '@/request/error'
import type { PageResult } from '@/types/api'
import type { DashboardProjectItem } from '@/types/dashboard'
import type {
  Project,
  ProjectCreatePayload,
  ProjectOverview,
  ProjectStatus,
  ProjectUpdatePayload,
} from '@/types/project'
import { nowLocalDateTime } from '@/utils/format'

const DEFAULT_PAGE_SIZE = 20
const MAX_PAGE_SIZE = 100
const NAME_MAX_LENGTH = 128
const DESCRIPTION_MAX_LENGTH = 2000

function readNumber(value: unknown, fallback: number): number {
  const parsed = Number(value)
  return Number.isFinite(parsed) ? parsed : fallback
}

function normalizeText(value: string | null | undefined): string | null {
  const text = (value ?? '').trim()
  return text ? text : null
}

function cloneProject(project: Project): Project {
  return { ...project }
}

function createInitialProjects(): Project[] {
  return [
    {
      id: 1001,
      name: '多模态知识图谱构建',
      description: '面向科研文献的多模态知识图谱构建与演化分析。',
      researchField: '知识工程',
      defaultModelProfileId: null,
      status: 'ACTIVE',
      startDate: '2026-01-10',
      endDate: '2026-12-31',
      createdAt: '2026-01-10T09:00:00',
      updatedAt: '2026-12-02T09:30:00',
      version: 3,
    },
    {
      id: 1002,
      name: 'RAG 检索增强综述',
      description: '整理检索增强生成的关键方法与评测指标。',
      researchField: '自然语言处理',
      defaultModelProfileId: null,
      status: 'ACTIVE',
      startDate: '2026-02-01',
      endDate: '2026-10-31',
      createdAt: '2026-02-01T10:20:00',
      updatedAt: '2026-12-01T14:10:00',
      version: 2,
    },
    {
      id: 1003,
      name: '科研文献智能摘要',
      description: '验证结构化摘要对文献阅读效率的提升效果。',
      researchField: '智能信息处理',
      defaultModelProfileId: null,
      status: 'ARCHIVED',
      startDate: '2025-09-01',
      endDate: '2026-06-30',
      createdAt: '2025-09-01T08:30:00',
      updatedAt: '2026-11-28T08:00:00',
      version: 5,
    },
    {
      id: 1004,
      name: '学术知识演化分析',
      description: '追踪学科主题迁移与知识条目增长趋势。',
      researchField: '科学计量学',
      defaultModelProfileId: null,
      status: 'ACTIVE',
      startDate: '2026-03-15',
      endDate: '2027-03-14',
      createdAt: '2026-03-15T11:00:00',
      updatedAt: '2026-11-20T10:00:00',
      version: 1,
    },
  ]
}

let projects: Project[] = createInitialProjects()
let projectSeq = 1004

/** 按 id 定位项目下标，不存在按 40400 处理 */
function requireProjectIndex(projectId: number): number {
  const index = projects.findIndex((project) => project.id === projectId)
  if (index < 0) {
    raiseApiError(ResultCode.NOT_FOUND, '项目不存在或已被删除', 404)
  }
  return index
}

/** 分页查询项目：关键字匹配名称或研究领域，按更新时间倒序 */
export function listProjectsMock(params?: Record<string, unknown>): PageResult<Project> {
  const status = typeof params?.status === 'string' ? params.status : ''
  const keyword = typeof params?.keyword === 'string' ? params.keyword.trim().toLowerCase() : ''
  const pageNum = Math.max(readNumber(params?.pageNum, 1), 1)
  const pageSize = Math.min(Math.max(readNumber(params?.pageSize, DEFAULT_PAGE_SIZE), 1), MAX_PAGE_SIZE)

  const filtered = projects
    .filter((project) => !status || project.status === status)
    .filter((project) => {
      if (!keyword) {
        return true
      }
      return (
        project.name.toLowerCase().includes(keyword) ||
        (project.researchField ?? '').toLowerCase().includes(keyword)
      )
    })
    .sort((left, right) => right.updatedAt.localeCompare(left.updatedAt))

  const start = (pageNum - 1) * pageSize
  return {
    records: filtered.slice(start, start + pageSize).map(cloneProject),
    total: filtered.length,
    pageNum,
    pageSize,
  }
}

/** 项目详情 */
export function getProjectMock(projectId: number): Project {
  return cloneProject(projects[requireProjectIndex(projectId)])
}

/** 创建项目：名称必填且不超过 128 字，状态固定为 ACTIVE */
export function createProjectMock(data: unknown): Project {
  const payload = (data ?? {}) as Partial<ProjectCreatePayload>
  const name = (payload.name ?? '').trim()
  if (!name) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '项目名称不能为空', 400)
  }
  if (name.length > NAME_MAX_LENGTH) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '项目名称不能超过 128 字', 400)
  }
  const description = normalizeText(payload.description)
  if (description && description.length > DESCRIPTION_MAX_LENGTH) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '项目描述不能超过 2000 字', 400)
  }

  projectSeq += 1
  const timestamp = nowLocalDateTime()
  const project: Project = {
    id: projectSeq,
    name,
    description,
    researchField: normalizeText(payload.researchField),
    defaultModelProfileId: null,
    status: 'ACTIVE',
    startDate: payload.startDate ?? null,
    endDate: payload.endDate ?? null,
    createdAt: timestamp,
    updatedAt: timestamp,
    version: 1,
  }
  projects.push(project)
  return cloneProject(project)
}

/** 更新项目（含归档）：版本不一致返回 40901 */
export function updateProjectMock(projectId: number, data: unknown): Project {
  const index = requireProjectIndex(projectId)
  const payload = (data ?? {}) as Partial<ProjectUpdatePayload>
  const current = projects[index]
  if (typeof payload.version !== 'number') {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '版本号不能为空', 400)
  }
  if (payload.version !== current.version) {
    raiseApiError(ResultCode.VERSION_CONFLICT, '数据已被修改，请刷新后重试', 409)
  }

  const name = (payload.name ?? '').trim()
  if (!name) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '项目名称不能为空', 400)
  }
  if (name.length > NAME_MAX_LENGTH) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '项目名称不能超过 128 字', 400)
  }
  const description = normalizeText(payload.description)
  if (description && description.length > DESCRIPTION_MAX_LENGTH) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '项目描述不能超过 2000 字', 400)
  }

  let status: ProjectStatus = current.status
  if (payload.status === 'ACTIVE' || payload.status === 'ARCHIVED') {
    status = payload.status
  } else if (payload.status) {
    raiseApiError(ResultCode.BUSINESS_RULE_VIOLATION, `不支持的项目状态：${payload.status}`, 422)
  }

  const updated: Project = {
    ...current,
    name,
    description,
    researchField: normalizeText(payload.researchField),
    status,
    startDate: payload.startDate ?? null,
    endDate: payload.endDate ?? null,
    updatedAt: nowLocalDateTime(),
    version: current.version + 1,
  }
  projects[index] = updated
  return cloneProject(updated)
}

/** 删除项目：模拟级联软删除，删除后列表与详情均不可见 */
export function deleteProjectMock(projectId: number): null {
  const index = requireProjectIndex(projectId)
  projects.splice(index, 1)
  return null
}

/** 项目概览：计数按项目 id 生成稳定的演示数据 */
export function getProjectOverviewMock(projectId: number): ProjectOverview {
  const project = projects[requireProjectIndex(projectId)]
  const seed = project.id % 3
  return {
    id: project.id,
    name: project.name,
    status: project.status,
    researchField: project.researchField,
    createdAt: project.createdAt,
    fileCount: 4 + seed,
    paperCount: 3 + seed,
    knowledgeCount: 12 + seed * 2,
    conversationCount: 2 + seed,
    pendingTaskCount: 1 + (seed % 2),
  }
}

/** 全部项目，供全局文献 Mock 统计关联项目数使用 */
export function listAllProjectsMock(): Project[] {
  return projects.map(cloneProject)
}

/** 仪表盘计数：进行中的项目数量（不含已归档） */
export function countActiveProjectsMock(): number {
  return projects.filter((project) => project.status === 'ACTIVE').length
}

/** 仪表盘最近项目：按更新时间倒序取前 N 条 */
export function listRecentProjectsMock(limit: number): DashboardProjectItem[] {
  return [...projects]
    .sort((left, right) => right.updatedAt.localeCompare(left.updatedAt))
    .slice(0, limit)
    .map((project) => ({
      id: project.id,
      name: project.name,
      status: project.status,
      updatedAt: project.updatedAt,
    }))
}

/** 重置项目 Mock 数据 */
export function resetProjectMock(): void {
  projects = createInitialProjects()
  projectSeq = 1004
}
