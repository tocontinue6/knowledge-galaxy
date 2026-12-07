import { raiseApiError, ResultCode } from '@/request/error'
import type { PageResult } from '@/types/api'
import type { FileItem, FileUploadResult, Folder } from '@/types/file'
import type { TaskItem } from '@/types/task'
import { nowLocalDateTime } from '@/utils/format'
import { createParseTaskMock, retryTaskForFileMock, seedFileTaskMock } from './task'

const DEFAULT_PAGE_SIZE = 20
const MAX_PAGE_SIZE = 100
const MAX_UPLOAD_BYTES = 50 * 1024 * 1024
const FOLDER_NAME_MAX_LENGTH = 128

/** 按项目隔离的 Mock 数据，切换项目互不影响 */
interface ProjectFileState {
  folders: Folder[]
  files: FileItem[]
  seq: number
}

const projectStates = new Map<number, ProjectFileState>()

/** 种子数据的文件描述，id 与 projectId 由状态容器补齐 */
type FileSeed = Omit<FileItem, 'id' | 'projectId'>

function createInitialState(projectId: number): ProjectFileState {
  const base = projectId * 10
  const folders: Folder[] = [
    {
      id: base + 1,
      projectId,
      parentId: 0,
      name: '研究论文',
      sortOrder: 1,
      createdAt: '2026-11-20T09:00:00',
    },
    {
      id: base + 2,
      projectId,
      parentId: base + 1,
      name: '2025 年文献',
      sortOrder: 1,
      createdAt: '2026-11-20T09:05:00',
    },
    {
      id: base + 3,
      projectId,
      parentId: 0,
      name: '项目资料',
      sortOrder: 2,
      createdAt: '2026-11-21T10:00:00',
    },
  ]

  const seeds: FileSeed[] = [
    {
      folderId: base + 1,
      fileName: '知识图谱构建方法综述.pdf',
      fileType: 'PDF',
      fileSize: 2460000,
      processStatus: 'COMPLETED',
      pageCount: 18,
      errorMessage: null,
      createdAt: '2026-11-22T09:12:00',
    },
    {
      folderId: base + 3,
      fileName: 'RAG 评测指标调研.pdf',
      fileType: 'PDF',
      fileSize: 1820000,
      processStatus: 'FAILED',
      pageCount: null,
      errorMessage: '未检测到文本层，需要 OCR（MVP 不支持）',
      createdAt: '2026-11-23T14:30:00',
    },
    {
      folderId: base + 3,
      fileName: '科研文献摘要实验设计.pdf',
      fileType: 'PDF',
      fileSize: 3120000,
      processStatus: 'PROCESSING',
      pageCount: null,
      errorMessage: null,
      createdAt: '2026-12-03T09:20:00',
    },
    {
      folderId: 0,
      fileName: '多模态学习调研笔记.pdf',
      fileType: 'PDF',
      fileSize: 980000,
      processStatus: 'UPLOADED',
      pageCount: null,
      errorMessage: null,
      createdAt: '2026-12-03T10:05:00',
    },
    {
      folderId: 0,
      fileName: 'Attention Is All You Need.pdf',
      fileType: 'PDF',
      fileSize: 4210000,
      processStatus: 'COMPLETED',
      pageCount: 32,
      errorMessage: null,
      createdAt: '2026-11-25T16:40:00',
    },
  ]

  let seq = base + 3
  const files: FileItem[] = seeds.map((seed) => {
    seq += 1
    return { ...seed, id: seq, projectId }
  })
  // 文件与任务状态保持同步，便于任务中心展示一致的数据
  files.forEach((file) => seedFileTaskMock(projectId, file.id, file.processStatus))

  return { folders, files, seq }
}

function ensureState(projectId: number): ProjectFileState {
  const existing = projectStates.get(projectId)
  if (existing) {
    return existing
  }
  const created = createInitialState(projectId)
  projectStates.set(projectId, created)
  return created
}

/** 只读查询文件记录，供文献 Mock 判断解析状态使用；不存在返回 null */
export function findFileMock(fileId: number): FileItem | null {
  for (const state of projectStates.values()) {
    const file = state.files.find((item) => item.id === fileId)
    if (file) {
      return { ...file }
    }
  }
  return null
}

/** 列出项目下全部文件（忽略目录与分页），供文献 Mock 汇总项目文献 */
export function listAllFilesMock(projectId: number): FileItem[] {
  return ensureState(projectId).files.map((file) => ({ ...file }))
}

function requireFile(fileId: number): { file: FileItem; state: ProjectFileState } {
  for (const state of projectStates.values()) {
    const file = state.files.find((item) => item.id === fileId)
    if (file) {
      return { file, state }
    }
  }
  raiseApiError(ResultCode.NOT_FOUND, '文件不存在或已删除', 404)
}

function requireFolder(folderId: number): { folder: Folder; state: ProjectFileState } {
  for (const state of projectStates.values()) {
    const folder = state.folders.find((item) => item.id === folderId)
    if (folder) {
      return { folder, state }
    }
  }
  raiseApiError(ResultCode.NOT_FOUND, '目录不存在或已删除', 404)
}

function assertFolderName(name: string): void {
  if (!name) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '文件夹名称不能为空', 400)
  }
  if (name.length > FOLDER_NAME_MAX_LENGTH) {
    raiseApiError(ResultCode.PARAM_VALIDATION_FAILED, '文件夹名称不能超过 128 字', 400)
  }
}

/** 目录必须存在于同一项目内，parentId=0 表示根目录 */
function assertFolderInProject(state: ProjectFileState, folderId: number): void {
  if (folderId === 0) {
    return
  }
  const exists = state.folders.some((folder) => folder.id === folderId)
  if (!exists) {
    raiseApiError(ResultCode.NOT_FOUND, '目标目录不存在', 404)
  }
}

/** 同项目同父目录下名称唯一，根目录同样参与校验 */
function assertFolderNameUnique(
  state: ProjectFileState,
  parentId: number,
  name: string,
  excludeId: number | null,
): void {
  const duplicated = state.folders.some(
    (folder) =>
      folder.parentId === parentId && folder.name === name && folder.id !== excludeId,
  )
  if (duplicated) {
    raiseApiError(ResultCode.STATE_CONFLICT, '同级目录下已存在同名文件夹', 409)
  }
}

/** 从目标父目录向上回溯，遇到自身说明会形成环 */
function assertNoCycle(state: ProjectFileState, folderId: number, parentId: number): void {
  let current = parentId
  let guard = 0
  while (current !== 0 && guard < 200) {
    if (current === folderId) {
      raiseApiError(ResultCode.BUSINESS_RULE_VIOLATION, '不能把目录移动到自身或其子目录下', 422)
    }
    const parent = state.folders.find((folder) => folder.id === current)
    if (!parent) {
      return
    }
    current = parent.parentId
    guard += 1
  }
}

/** 分页查询项目文件：按目录过滤，folderId=0 表示根目录 */
export function listProjectFilesMock(
  projectId: number,
  params?: Record<string, unknown>,
): PageResult<FileItem> {
  const state = ensureState(projectId)
  const folderId = Number(params?.folderId ?? 0) || 0
  const keyword = typeof params?.keyword === 'string' ? params.keyword.trim().toLowerCase() : ''
  const pageNum = Math.max(Number(params?.pageNum ?? 1) || 1, 1)
  const pageSize = Math.min(
    Math.max(Number(params?.pageSize ?? DEFAULT_PAGE_SIZE) || DEFAULT_PAGE_SIZE, 1),
    MAX_PAGE_SIZE,
  )

  const filtered = state.files
    .filter((file) => file.folderId === folderId)
    .filter((file) => !keyword || file.fileName.toLowerCase().includes(keyword))
    .sort((left, right) => right.id - left.id)
  const start = (pageNum - 1) * pageSize
  return {
    records: filtered.slice(start, start + pageSize).map((file) => ({ ...file })),
    total: filtered.length,
    pageNum,
    pageSize,
  }
}

/** 文件详情 */
export function getFileMock(fileId: number): FileItem {
  return { ...requireFile(fileId).file }
}

/** 上传文件：Mock 直接落库并创建解析任务，duplicated 固定为 false */
export function uploadProjectFileMock(projectId: number, data: unknown): FileUploadResult {
  const state = ensureState(projectId)
  const form = data instanceof FormData ? data : null
  const rawFile = form?.get('file')
  if (!(rawFile instanceof File)) {
    raiseApiError(ResultCode.PARAM_INVALID, '请选择要上传的文件', 400)
  }
  if (!rawFile.name.toLowerCase().endsWith('.pdf')) {
    raiseApiError(ResultCode.PARAM_INVALID, '仅支持 PDF 文件', 400)
  }
  if (rawFile.size > MAX_UPLOAD_BYTES) {
    raiseApiError(ResultCode.BUSINESS_RULE_VIOLATION, '文件大小超过 50MB 限制', 422)
  }

  const rawFolderId = form?.get('folderId')
  const folderId = typeof rawFolderId === 'string' && rawFolderId ? Number(rawFolderId) : 0
  assertFolderInProject(state, folderId)

  state.seq += 1
  const file: FileItem = {
    id: state.seq,
    projectId,
    folderId,
    fileName: rawFile.name,
    fileType: 'PDF',
    fileSize: rawFile.size,
    processStatus: 'UPLOADED',
    pageCount: null,
    errorMessage: null,
    createdAt: nowLocalDateTime(),
  }
  state.files.push(file)
  const task = createParseTaskMock(projectId, file.id)
  return {
    fileId: file.id,
    fileName: file.fileName,
    fileSize: file.fileSize,
    processStatus: file.processStatus,
    taskId: task.id,
    duplicated: false,
  }
}

/** 删除文件：模拟软删除，从列表移除 */
export function deleteFileMock(fileId: number): null {
  const { file, state } = requireFile(fileId)
  const index = state.files.indexOf(file)
  if (index >= 0) {
    state.files.splice(index, 1)
  }
  return null
}

/** 移动文件到指定目录，folderId=0 表示根目录 */
export function moveFileMock(fileId: number, data: unknown): FileItem {
  const { file, state } = requireFile(fileId)
  const payload = (data ?? {}) as { folderId?: number }
  const folderId = payload.folderId ?? 0
  assertFolderInProject(state, folderId)
  file.folderId = folderId
  return { ...file }
}

/** 重试解析：复用任务重试规则，并把文件状态回退为待处理 */
export function retryFileMock(fileId: number): TaskItem {
  const { file } = requireFile(fileId)
  const task = retryTaskForFileMock(fileId)
  file.processStatus = 'UPLOADED'
  file.errorMessage = null
  file.pageCount = null
  return task
}

/** 查询项目全部文件夹：返回扁平列表，由前端组树 */
export function listFoldersMock(projectId: number): Folder[] {
  return ensureState(projectId)
    .folders.map((folder) => ({ ...folder }))
    .sort(
      (left, right) =>
        left.parentId - right.parentId || left.sortOrder - right.sortOrder || left.id - right.id,
    )
}

/** 创建文件夹：同父重名返回 40900 */
export function createFolderMock(projectId: number, data: unknown): Folder {
  const state = ensureState(projectId)
  const payload = (data ?? {}) as { name?: string; parentId?: number }
  const name = (payload.name ?? '').trim()
  assertFolderName(name)

  const parentId = payload.parentId ?? 0
  assertFolderInProject(state, parentId)
  assertFolderNameUnique(state, parentId, name, null)

  state.seq += 1
  const folder: Folder = {
    id: state.seq,
    projectId,
    parentId,
    name,
    sortOrder: 0,
    createdAt: nowLocalDateTime(),
  }
  state.folders.push(folder)
  return { ...folder }
}

/** 更新文件夹：改名、移动父目录、调整排序共用同一接口 */
export function updateFolderMock(folderId: number, data: unknown): Folder {
  const { folder, state } = requireFolder(folderId)
  const payload = (data ?? {}) as { name?: string; parentId?: number; sortOrder?: number }
  const name = (payload.name ?? '').trim()
  assertFolderName(name)

  const parentId = payload.parentId ?? folder.parentId
  assertFolderInProject(state, parentId)
  if (parentId !== folder.parentId) {
    assertNoCycle(state, folderId, parentId)
  }
  assertFolderNameUnique(state, parentId, name, folderId)

  folder.name = name
  folder.parentId = parentId
  folder.sortOrder = payload.sortOrder ?? folder.sortOrder
  return { ...folder }
}

/** 删除文件夹：非空目录返回 42200 */
export function deleteFolderMock(folderId: number): null {
  const { folder, state } = requireFolder(folderId)
  const hasChildren = state.folders.some((item) => item.parentId === folderId)
  const hasFiles = state.files.some((item) => item.folderId === folderId)
  if (hasChildren || hasFiles) {
    raiseApiError(ResultCode.BUSINESS_RULE_VIOLATION, '目录非空，请先移动或删除其中的内容', 422)
  }
  const index = state.folders.indexOf(folder)
  if (index >= 0) {
    state.folders.splice(index, 1)
  }
  return null
}

/** 重置文件与文件夹 Mock 数据 */
export function resetFileMock(): void {
  projectStates.clear()
}
