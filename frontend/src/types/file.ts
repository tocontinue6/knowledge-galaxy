/** 文件处理状态，与后端 biz_file.process_status 取值一致 */
export type FileProcessStatus = 'UPLOADING' | 'UPLOADED' | 'PROCESSING' | 'COMPLETED' | 'FAILED'

/** 文件实体，字段与后端 FileResponse 一一对应（id 均为数字） */
export interface FileItem {
  id: number
  projectId: number
  folderId: number
  fileName: string
  fileType: string
  fileSize: number
  processStatus: FileProcessStatus
  /** 文件来源：UPLOAD / REFERENCE_DOWNLOAD */
  source?: string
  pageCount: number | null
  errorMessage: string | null
  createdAt: string
}

/** 文件分页查询参数，folderId=0 表示项目根目录 */
export interface FileListQuery {
  folderId: number
  keyword?: string
  pageNum: number
  pageSize: number
}

/** 上传结果，与后端 FileUploadResponse 一致；duplicated=true 表示复用了同内容的历史记录 */
export interface FileUploadResult {
  fileId: number
  fileName: string
  fileSize: number
  processStatus: FileProcessStatus
  taskId: number | null
  duplicated: boolean
}

/** 文件夹，后端返回扁平结构，parentId=0 表示项目根目录 */
export interface Folder {
  id: number
  projectId: number
  parentId: number
  name: string
  sortOrder: number
  createdAt: string
}

/** 创建文件夹请求体，parentId=0 表示建在根目录下 */
export interface FolderCreatePayload {
  name: string
  parentId: number
}

/** 更新文件夹请求体：改名的同时可调整父目录与排序 */
export interface FolderUpdatePayload {
  name: string
  parentId: number
  sortOrder: number
}
