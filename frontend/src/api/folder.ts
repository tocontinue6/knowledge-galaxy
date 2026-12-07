import { http } from '@/request/http'
import type { Folder, FolderCreatePayload, FolderUpdatePayload } from '@/types/file'

/** 查询项目全部文件夹：后端返回扁平数组，前端自行组树 */
export function fetchFolders(projectId: number): Promise<Folder[]> {
  return http.get<Folder[]>(`/v1/projects/${projectId}/folders`)
}

/** 创建文件夹，parentId=0 表示建在根目录下 */
export function createFolder(projectId: number, payload: FolderCreatePayload): Promise<Folder> {
  return http.post<Folder>(`/v1/projects/${projectId}/folders`, payload)
}

/** 更新文件夹：改名、移动父目录、调整排序共用同一接口 */
export function updateFolder(folderId: number, payload: FolderUpdatePayload): Promise<Folder> {
  return http.put<Folder>(`/v1/folders/${folderId}`, payload)
}

/** 删除文件夹：仅允许删除空目录，非空返回 42200 */
export function removeFolder(folderId: number): Promise<null> {
  return http.delete<null>(`/v1/folders/${folderId}`)
}
