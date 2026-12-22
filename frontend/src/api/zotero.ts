import { http } from '@/request/http'
import type {
  ZoteroAuthorizeResult,
  ZoteroCollection,
  ZoteroConnection,
  ZoteroConnectionsResult,
  ZoteroIdentitiesResult,
  ZoteroImportJob,
  ZoteroImportJobDetail,
  ZoteroImportPayload,
  ZoteroImportStartResult,
  ZoteroItemDetail,
  ZoteroItemPage,
  ZoteroLibrariesResult,
  ZoteroLibraryType,
  ZoteroSyncStartResult,
} from '@/types/zotero'

/** 当前用户的 Zotero 连接列表（含开发期 API Key 开关状态） */
export function fetchZoteroConnections(): Promise<ZoteroConnectionsResult> {
  return http.get<ZoteroConnectionsResult>('/v1/zotero/connections')
}

/** 发起 Zotero 文献库授权连接（返回 Zotero 授权页地址） */
export function authorizeZoteroConnection(reconnectId?: number): Promise<ZoteroAuthorizeResult> {
  return http.post<ZoteroAuthorizeResult>(
    '/v1/zotero/connections/authorize',
    reconnectId ? { reconnectId } : {},
  )
}

/** 重新授权已有连接 */
export function reauthorizeZoteroConnection(id: number): Promise<ZoteroAuthorizeResult> {
  return http.post<ZoteroAuthorizeResult>(`/v1/zotero/connections/${id}/reauthorize`)
}

/** 开发/测试期使用手动 API Key 连接（prod 后端关闭该入口） */
export function connectZoteroApiKey(apiKey: string): Promise<ZoteroConnection> {
  return http.post<ZoteroConnection>('/v1/zotero/connections/api-key', { apiKey })
}

/** 断开连接：不删除已导入数据 */
export function disconnectZotero(id: number): Promise<null> {
  return http.delete<null>(`/v1/zotero/connections/${id}`)
}

/** 当前用户已绑定的 Zotero 登录身份 */
export function fetchZoteroIdentities(): Promise<ZoteroIdentitiesResult> {
  return http.get<ZoteroIdentitiesResult>('/v1/auth/zotero/identities')
}

/** 发起绑定 Zotero 登录身份（返回 Zotero 授权页地址） */
export function authorizeZoteroBind(): Promise<ZoteroAuthorizeResult> {
  return http.post<ZoteroAuthorizeResult>('/v1/auth/zotero/bind')
}

/** 解绑 Zotero 登录身份（需保留其他登录方式） */
export function unbindZoteroIdentity(): Promise<null> {
  return http.delete<null>('/v1/auth/zotero/bind')
}

/** 当前连接可访问的文献库（个人 + 群组） */
export function fetchZoteroLibraries(integrationId: number): Promise<ZoteroLibrariesResult> {
  return http.get<ZoteroLibrariesResult>('/v1/zotero/library', { integrationId })
}

/** 指定文献库的 Collection 列表 */
export function fetchZoteroCollections(params: {
  integrationId: number
  libraryType: ZoteroLibraryType
  libraryId: string
}): Promise<ZoteroCollection[]> {
  return http.get<ZoteroCollection[]>('/v1/zotero/collections', params)
}

/** 条目分页浏览（可按 Collection 过滤） */
export function fetchZoteroItems(params: {
  integrationId: number
  libraryType: ZoteroLibraryType
  libraryId: string
  collectionKey?: string
  page?: number
  pageSize?: number
}): Promise<ZoteroItemPage> {
  const query: Record<string, unknown> = {
    integrationId: params.integrationId,
    libraryType: params.libraryType,
    libraryId: params.libraryId,
    page: params.page ?? 1,
    pageSize: params.pageSize ?? 25,
  }
  if (params.collectionKey) {
    query.collectionKey = params.collectionKey
  }
  return http.get<ZoteroItemPage>('/v1/zotero/items', query)
}

/** 条目详情（含附件与批注摘要） */
export function fetchZoteroItemDetail(params: {
  integrationId: number
  libraryType: ZoteroLibraryType
  libraryId: string
  itemKey: string
}): Promise<ZoteroItemDetail> {
  return http.get<ZoteroItemDetail>(`/v1/zotero/items/${params.itemKey}`, {
    integrationId: params.integrationId,
    libraryType: params.libraryType,
    libraryId: params.libraryId,
  })
}

/** 手动触发增量同步（仅刷新已导入条目与批注，不自动导入新增条目） */
export function syncZoteroConnection(integrationId: number): Promise<ZoteroSyncStartResult> {
  return http.post<ZoteroSyncStartResult>(`/v1/zotero/connections/${integrationId}/sync`)
}

/** 创建 Zotero 导入任务（返回批次与异步任务 ID） */
export function startZoteroImport(
  projectId: number,
  payload: ZoteroImportPayload,
): Promise<ZoteroImportStartResult> {
  return http.post<ZoteroImportStartResult>(`/v1/projects/${projectId}/zotero/import`, payload)
}

/** 项目下的 Zotero 导入批次列表 */
export function fetchZoteroImportJobs(projectId: number): Promise<ZoteroImportJob[]> {
  return http.get<ZoteroImportJob[]>(`/v1/projects/${projectId}/zotero/import-jobs`)
}

/** 导入批次详情（进度与逐条结果分页） */
export function fetchZoteroImportJob(
  jobId: number,
  page = 1,
  pageSize = 20,
): Promise<ZoteroImportJobDetail> {
  return http.get<ZoteroImportJobDetail>(`/v1/zotero/import-jobs/${jobId}`, { page, pageSize })
}

/** 取消进行中的导入任务 */
export function cancelZoteroImportJob(jobId: number): Promise<ZoteroImportJob> {
  return http.post<ZoteroImportJob>(`/v1/zotero/import-jobs/${jobId}/cancel`)
}

/** 仅重试失败条目 */
export function retryZoteroImportJob(jobId: number): Promise<ZoteroImportJob> {
  return http.post<ZoteroImportJob>(`/v1/zotero/import-jobs/${jobId}/retry-failed`)
}
