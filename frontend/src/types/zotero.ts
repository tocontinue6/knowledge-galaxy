/** Zotero 连接状态，与后端 biz_user_integration.status 一致 */
export type ZoteroConnectionStatus = 'ACTIVE' | 'EXPIRED' | 'REVOKED' | 'ERROR'

/** Zotero 连接信息（不含任何凭证） */
export interface ZoteroConnection {
  id: number
  provider: string
  externalUserId: string
  externalUsername: string | null
  credentialType: 'OAUTH1' | 'API_KEY'
  permissionScope: string | null
  status: ZoteroConnectionStatus
  lastSyncAt: string | null
  lastSyncStatus: string | null
  lastSyncMessage: string | null
  createdAt: string
}

/** 连接列表结果：devApiKeyEnabled 仅非 prod 且开关开启时为 true */
export interface ZoteroConnectionsResult {
  connections: ZoteroConnection[]
  devApiKeyEnabled: boolean
}

/** 发起授权的返回：前端跳转 authorizeUrl */
export interface ZoteroAuthorizeResult {
  authorizeUrl: string
  state: string
}

/** 已绑定的 Zotero 登录身份 */
export interface ZoteroIdentity {
  id: number
  provider: string
  providerUserId: string
  providerUsername: string | null
  createdAt: string
}

/** 登录方式概览：用于解绑保护提示与补设邮箱/密码入口 */
export interface ZoteroIdentitiesResult {
  identities: ZoteroIdentity[]
  hasPassword: boolean
  hasEmail: boolean
}

/** 文献库类型：个人库 / 群组库 */
export type ZoteroLibraryType = 'USER' | 'GROUP'

/** 可访问的 Zotero 文献库 */
export interface ZoteroLibrary {
  libraryType: ZoteroLibraryType
  libraryId: string
  name: string
}

/** 当前连接可访问的文献库列表 */
export interface ZoteroLibrariesResult {
  integrationId: number
  externalUsername: string | null
  libraries: ZoteroLibrary[]
}

/** Zotero Collection（分类）：parentKey 为空表示顶层 */
export interface ZoteroCollection {
  key: string
  name: string
  parentKey: string | null
  version: number
}

/** Zotero 条目摘要 */
export interface ZoteroItemSummary {
  key: string
  title: string
  itemType: string
  creators: string[]
  year: string | null
  publicationTitle: string | null
  doi: string | null
}

/** Zotero 条目分页结果 */
export interface ZoteroItemPage {
  items: ZoteroItemSummary[]
  page: number
  pageSize: number
  total: number
}

/** Zotero 附件摘要 */
export interface ZoteroAttachmentSummary {
  key: string
  title: string
  contentType: string
  linkMode: string
}

/** Zotero 条目详情 */
export interface ZoteroItemDetail {
  item: ZoteroItemSummary
  attachments: ZoteroAttachmentSummary[]
  annotationCount: number
}

/** 导入范围：整个文献库 / 当前分类 / 多选分类 / 勾选条目 */
export type ZoteroImportScopeType = 'ALL' | 'COLLECTION' | 'COLLECTIONS' | 'ITEMS'

/** 导入批次状态 */
export type ZoteroImportJobStatus =
  | 'PENDING'
  | 'RUNNING'
  | 'PARTIAL_SUCCESS'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'CANCELLED'

/** Zotero 导入批次 */
export interface ZoteroImportJob {
  id: number
  projectId: number
  integrationId: number
  taskId: number | null
  libraryType: ZoteroLibraryType
  libraryId: string
  scopeType: ZoteroImportScopeType
  status: ZoteroImportJobStatus
  stage: string
  totalItems: number
  processedItems: number
  successCount: number
  skippedCount: number
  failedCount: number
  errorSummary: string | null
  startedAt: string | null
  finishedAt: string | null
  createdAt: string
}

/** 导入批次内逐条结果 */
export interface ZoteroImportJobItem {
  id: number
  externalKey: string
  itemType: string
  title: string | null
  status: 'PENDING' | 'SUCCEEDED' | 'SKIPPED' | 'FAILED'
  errorCode: string | null
  errorMessage: string | null
  paperId: number | null
}

/** 导入批次详情 */
export interface ZoteroImportJobDetail {
  job: ZoteroImportJob
  items: ZoteroImportJobItem[]
  itemTotal: number
  itemPage: number
  itemPageSize: number
}

/** 创建导入任务回执 */
export interface ZoteroImportStartResult {
  jobId: number
  taskId: number
}

/** 手动增量同步回执 */
export interface ZoteroSyncStartResult {
  taskId: number
}

/** 创建导入任务请求 */
export interface ZoteroImportPayload {
  integrationId: number
  libraryType: ZoteroLibraryType
  libraryId: string
  scopeType: ZoteroImportScopeType
  collectionKey?: string
  collectionKeys?: string[]
  itemKeys?: string[]
  includeAnnotations?: boolean
  refreshMetadata?: boolean
  allowDuplicates?: boolean
}
