import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type { FileItem, FileListQuery, FileUploadResult } from '@/types/file'
import type { TaskItem } from '@/types/task'

/** 上传可能传 50MB 文件，单独放宽超时，避免沿用全局 30 秒 */
const UPLOAD_TIMEOUT_MS = 120000

/**
 * 上传文件：multipart 字段名固定为 file，folderId=0 表示根目录。
 * 进度回调把 axios 事件换算成 0-100 的百分比，供弹窗进度条使用。
 */
export function uploadProjectFile(
  projectId: number,
  file: File,
  folderId: number,
  onProgress?: (percent: number) => void,
): Promise<FileUploadResult> {
  const formData = new FormData()
  formData.append('file', file)
  formData.append('folderId', String(folderId))
  return http.upload<FileUploadResult>(`/v1/projects/${projectId}/files`, formData, {
    timeout: UPLOAD_TIMEOUT_MS,
    onUploadProgress: onProgress,
  })
}

/** 分页查询项目文件：按目录过滤，keyword 为空时不传 */
export function fetchProjectFiles(
  projectId: number,
  query: FileListQuery,
): Promise<PageResult<FileItem>> {
  const params: Record<string, unknown> = {
    folderId: query.folderId,
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
  const keyword = query.keyword?.trim()
  if (keyword) {
    params.keyword = keyword
  }
  return http.get<PageResult<FileItem>>(`/v1/projects/${projectId}/files`, params)
}

/** 文件详情 */
export function fetchFile(fileId: number): Promise<FileItem> {
  return http.get<FileItem>(`/v1/files/${fileId}`)
}

/** 删除文件：后端软删除，返回 data 为 null */
export function removeFile(fileId: number): Promise<null> {
  return http.delete<null>(`/v1/files/${fileId}`)
}

/** 下载文件内容（用于引用论文 PDF 等未解析文件） */
export function downloadProjectFile(fileId: number): Promise<ArrayBuffer> {
  return http.download(`/v1/files/${fileId}/download`)
}

/** 重新提交解析：仅失败文件可用，返回对应的任务对象 */
export function retryFile(fileId: number): Promise<TaskItem> {
  return http.post<TaskItem>(`/v1/files/${fileId}/retry`)
}

/** 移动文件到指定目录，folderId=0 表示根目录 */
export function moveFile(fileId: number, folderId: number): Promise<FileItem> {
  return http.post<FileItem>(`/v1/files/${fileId}/move`, { folderId })
}
