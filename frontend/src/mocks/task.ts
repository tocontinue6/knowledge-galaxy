import { raiseApiError, ResultCode } from '@/request/error'
import type { PageResult } from '@/types/api'
import type { FileProcessStatus } from '@/types/file'
import type { TaskItem, TaskStatus } from '@/types/task'
import { nowLocalDateTime } from '@/utils/format'

const DEFAULT_PAGE_SIZE = 20
const MAX_PAGE_SIZE = 100
const MAX_RETRY = 3

/** 与后端一致：等待中与运行中都属于活动状态 */
const ACTIVE_STATUSES: TaskStatus[] = ['PENDING', 'RUNNING']

/** 文件状态到任务状态的映射，用于种子数据保持两处状态一致 */
const FILE_STATUS_TO_TASK: Record<FileProcessStatus, { status: TaskStatus; progress: number }> = {
  UPLOADING: { status: 'PENDING', progress: 0 },
  UPLOADED: { status: 'PENDING', progress: 0 },
  PROCESSING: { status: 'RUNNING', progress: 60 },
  COMPLETED: { status: 'COMPLETED', progress: 100 },
  FAILED: { status: 'FAILED', progress: 80 },
}

const SEED_FAILED_MESSAGE = '解析失败：未检测到可提取的文本层，需要 OCR（MVP 不支持）'

/** 初始任务：覆盖运行中、失败、完成三种状态，便于演示筛选与重试 */
function createInitialTasks(): TaskItem[] {
  return [
    {
      id: 7001,
      projectId: 1001,
      taskType: 'PARSE',
      businessId: 9101,
      status: 'RUNNING',
      progress: 45,
      retryCount: 0,
      maxRetry: MAX_RETRY,
      errorMessage: null,
      startedAt: '2026-12-03T09:30:00',
      finishedAt: null,
      createdAt: '2026-12-03T09:29:40',
    },
    {
      id: 7002,
      projectId: 1001,
      taskType: 'PARSE',
      businessId: 9102,
      status: 'FAILED',
      progress: 60,
      retryCount: 1,
      maxRetry: MAX_RETRY,
      errorMessage: SEED_FAILED_MESSAGE,
      startedAt: '2026-12-02T15:10:00',
      finishedAt: '2026-12-02T15:11:20',
      createdAt: '2026-12-02T15:09:50',
    },
    {
      id: 7003,
      projectId: 1002,
      taskType: 'PARSE',
      businessId: 9103,
      status: 'COMPLETED',
      progress: 100,
      retryCount: 0,
      maxRetry: MAX_RETRY,
      errorMessage: null,
      startedAt: '2026-12-01T10:00:00',
      finishedAt: '2026-12-01T10:00:35',
      createdAt: '2026-12-01T09:59:50',
    },
  ]
}

let tasks: TaskItem[] = createInitialTasks()
let taskSeq = 7003

function cloneTask(task: TaskItem): TaskItem {
  return { ...task }
}

function requireTask(taskId: number): TaskItem {
  const task = tasks.find((item) => item.id === taskId)
  if (!task) {
    raiseApiError(ResultCode.NOT_FOUND, '任务不存在', 404)
  }
  return task
}

/** 局部更新任务并返回快照，避免调用方直接持有 Mock 内部对象 */
function applyTaskPatch(task: TaskItem, patch: Partial<TaskItem>): TaskItem {
  Object.assign(task, patch)
  return cloneTask(task)
}

/** 构造一条待入队的解析任务，是否入库由调用方决定 */
function buildTask(projectId: number, businessId: number): TaskItem {
  taskSeq += 1
  return {
    id: taskSeq,
    projectId,
    taskType: 'PARSE',
    businessId,
    status: 'PENDING',
    progress: 0,
    retryCount: 0,
    maxRetry: MAX_RETRY,
    errorMessage: null,
    startedAt: null,
    finishedAt: null,
    createdAt: nowLocalDateTime(),
  }
}

/** 分页查询任务：按状态过滤，按 id 倒序 */
export function listTasksMock(params?: Record<string, unknown>): PageResult<TaskItem> {
  const status = typeof params?.status === 'string' ? params.status : ''
  const pageNum = Math.max(Number(params?.pageNum ?? 1) || 1, 1)
  const pageSize = Math.min(
    Math.max(Number(params?.pageSize ?? DEFAULT_PAGE_SIZE) || DEFAULT_PAGE_SIZE, 1),
    MAX_PAGE_SIZE,
  )

  const filtered = tasks
    .filter((task) => !status || task.status === status)
    .sort((left, right) => right.id - left.id)
  const start = (pageNum - 1) * pageSize
  return {
    records: filtered.slice(start, start + pageSize).map(cloneTask),
    total: filtered.length,
    pageNum,
    pageSize,
  }
}

/** 任务详情：摘要与知识抽取任务按轮询次数推进状态，其余任务原样返回 */
export function getTaskMock(taskId: number): TaskItem {
  const task = requireTask(taskId)
  if (task.taskType === 'SUMMARY' || task.taskType === 'KNOWLEDGE') {
    return advanceAsyncTask(task)
  }
  return cloneTask(task)
}

/**
 * 摘要与知识抽取任务 Mock 只模拟状态推进，业务产物由各自 Mock 在任务完成后生成。
 * 每次查询推进一步：等待中 → 运行中 → 已完成，便于前端验证 2 秒轮询与刷新。
 */
function advanceAsyncTask(task: TaskItem): TaskItem {
  if (task.status === 'PENDING') {
    return applyTaskPatch(task, {
      status: 'RUNNING',
      progress: 50,
      startedAt: nowLocalDateTime(),
    })
  }
  if (task.status === 'RUNNING') {
    return applyTaskPatch(task, {
      status: 'COMPLETED',
      progress: 100,
      finishedAt: nowLocalDateTime(),
    })
  }
  return cloneTask(task)
}

/** 重试任务：只有失败且未达上限的任务可以重试 */
export function retryTaskMock(taskId: number): TaskItem {
  const task = requireTask(taskId)
  if (task.status !== 'FAILED') {
    raiseApiError(ResultCode.STATE_CONFLICT, '只有失败的任务可以重试', 409)
  }
  if (task.retryCount >= task.maxRetry) {
    raiseApiError(ResultCode.STATE_CONFLICT, '重试次数已达上限', 409)
  }
  return applyTaskPatch(task, {
    status: 'PENDING',
    progress: 0,
    retryCount: task.retryCount + 1,
    errorMessage: null,
    startedAt: null,
    finishedAt: null,
  })
}

/** 取消任务：只有等待中或运行中的任务可以取消 */
export function cancelTaskMock(taskId: number): TaskItem {
  const task = requireTask(taskId)
  if (!ACTIVE_STATUSES.includes(task.status)) {
    raiseApiError(ResultCode.STATE_CONFLICT, '当前状态不允许取消', 409)
  }
  return applyTaskPatch(task, { status: 'CANCELLED', finishedAt: nowLocalDateTime() })
}

/**
 * 创建文献摘要任务：与真实后端一致，同一文献存在进行中的任务时直接复用。
 * 摘要任务不挂在项目下，projectId 为 null。
 */
export function createSummaryTaskMock(paperId: number): TaskItem {
  const existing = findLatestSummaryTaskMock(paperId)
  if (existing && ACTIVE_STATUSES.includes(existing.status)) {
    return cloneTask(existing)
  }
  taskSeq += 1
  const task: TaskItem = {
    id: taskSeq,
    projectId: null,
    taskType: 'SUMMARY',
    businessId: paperId,
    status: 'PENDING',
    progress: 0,
    retryCount: 0,
    maxRetry: 2,
    errorMessage: null,
    startedAt: null,
    finishedAt: null,
    createdAt: nowLocalDateTime(),
  }
  tasks.push(task)
  return cloneTask(task)
}

/** 按文献查最近一条摘要任务，未创建过时返回 null（调用方只读，不修改返回对象） */
export function findLatestSummaryTaskMock(paperId: number): TaskItem | null {
  const candidates = tasks
    .filter((task) => task.taskType === 'SUMMARY' && task.businessId === paperId)
    .sort((left, right) => right.id - left.id)
  return candidates.length > 0 ? candidates[0] : null
}

/**
 * 创建知识抽取任务：与真实后端一致，同一文献存在进行中的抽取任务时直接复用。
 * 抽取任务挂在项目下，便于任务中心按项目排查。
 */
export function createKnowledgeTaskMock(projectId: number, paperId: number): TaskItem {
  const existing = tasks.find(
    (task) =>
      task.taskType === 'KNOWLEDGE' &&
      task.businessId === paperId &&
      ACTIVE_STATUSES.includes(task.status),
  )
  if (existing) {
    return cloneTask(existing)
  }
  taskSeq += 1
  const task: TaskItem = {
    id: taskSeq,
    projectId,
    taskType: 'KNOWLEDGE',
    businessId: paperId,
    status: 'PENDING',
    progress: 0,
    retryCount: 0,
    maxRetry: 2,
    errorMessage: null,
    startedAt: null,
    finishedAt: null,
    createdAt: nowLocalDateTime(),
  }
  tasks.push(task)
  return cloneTask(task)
}

/** 只读任务快照，不推进状态，供其他 Mock 判断任务是否已完成 */
export function findTaskSnapshotMock(taskId: number): TaskItem | null {
  const task = tasks.find((item) => item.id === taskId)
  return task ? cloneTask(task) : null
}

/** 为已存在的文件补一条解析任务，模拟后端按 dedup_key 复用活动任务 */
export function createParseTaskMock(projectId: number, fileId: number): TaskItem {
  const existing = tasks.find(
    (task) =>
      task.businessId === fileId && task.taskType === 'PARSE' && ACTIVE_STATUSES.includes(task.status),
  )
  if (existing) {
    return cloneTask(existing)
  }
  const task = buildTask(projectId, fileId)
  tasks.push(task)
  return cloneTask(task)
}

/** 生成与文件状态匹配的历史任务，仅用于 Mock 种子数据 */
export function seedFileTaskMock(
  projectId: number,
  fileId: number,
  fileStatus: FileProcessStatus,
): void {
  const mapped = FILE_STATUS_TO_TASK[fileStatus]
  const createdAt = nowLocalDateTime()
  const task = buildTask(projectId, fileId)
  task.status = mapped.status
  task.progress = mapped.progress
  task.retryCount = mapped.status === 'FAILED' ? 1 : 0
  task.errorMessage = mapped.status === 'FAILED' ? SEED_FAILED_MESSAGE : null
  task.startedAt = mapped.status === 'PENDING' ? null : createdAt
  task.finishedAt =
    mapped.status === 'COMPLETED' || mapped.status === 'FAILED' ? createdAt : null
  tasks.push(task)
}

/** 文件维度的重试：定位该文件最新的解析任务后复用任务重试规则 */
export function retryTaskForFileMock(fileId: number): TaskItem {
  const candidates = tasks
    .filter((task) => task.businessId === fileId && task.taskType === 'PARSE')
    .sort((left, right) => right.id - left.id)
  if (candidates.length === 0) {
    raiseApiError(ResultCode.NOT_FOUND, '未找到可重试的解析任务', 404)
  }
  return retryTaskMock(candidates[0].id)
}

/** 重置任务 Mock 数据 */
export function resetTaskMock(): void {
  tasks = createInitialTasks()
  taskSeq = 7003
}
