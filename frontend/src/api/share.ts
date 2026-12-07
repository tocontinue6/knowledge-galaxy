import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type {
  ShareCreatePayload,
  ShareRecord,
  ShareUpdatePayload,
  SharedGraph,
  SharedNodePayload,
  SharedRelationPayload,
} from '@/types/share'

/** 创建定向分享：后端校验资源归属并生成快照，同时通知接收人 */
export function createShare(payload: ShareCreatePayload): Promise<ShareRecord> {
  return http.post<ShareRecord>('/v1/shares', payload)
}

/** 我发出的分享 */
export function fetchMyShares(query: {
  pageNum: number
  pageSize: number
}): Promise<PageResult<ShareRecord>> {
  return http.get<PageResult<ShareRecord>>('/v1/shares/mine', {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  })
}

/** 分享给我的资源 */
export function fetchReceivedShares(query: {
  pageNum: number
  pageSize: number
}): Promise<PageResult<ShareRecord>> {
  return http.get<PageResult<ShareRecord>>('/v1/shares/received', {
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  })
}

/** 撤销分享，仅分享发起人可操作 */
export function revokeShare(shareId: number): Promise<null> {
  return http.delete<null>(`/v1/shares/${shareId}`)
}

/** 调整分享权限与有效期，仅分享发起人可操作 */
export function updateShare(shareId: number, payload: ShareUpdatePayload): Promise<ShareRecord> {
  return http.put<ShareRecord>(`/v1/shares/${shareId}`, payload)
}

/** 打开共享知识图谱：VIEW 只读，EDIT 可编辑 */
export function fetchSharedGraph(shareId: number): Promise<SharedGraph> {
  return http.get<SharedGraph>(`/v1/shares/${shareId}/graph`)
}

export function createSharedGraphNode(
  shareId: number,
  payload: SharedNodePayload,
): Promise<SharedGraph> {
  return http.post<SharedGraph>(`/v1/shares/${shareId}/graph/nodes`, payload)
}

export function updateSharedGraphNode(
  shareId: number,
  nodeId: number,
  payload: SharedNodePayload,
): Promise<SharedGraph> {
  return http.put<SharedGraph>(`/v1/shares/${shareId}/graph/nodes/${nodeId}`, payload)
}

export function deleteSharedGraphNode(shareId: number, nodeId: number): Promise<SharedGraph> {
  return http.delete<SharedGraph>(`/v1/shares/${shareId}/graph/nodes/${nodeId}`)
}

export function createSharedGraphRelation(
  shareId: number,
  payload: SharedRelationPayload,
): Promise<SharedGraph> {
  return http.post<SharedGraph>(`/v1/shares/${shareId}/graph/relations`, payload)
}

export function deleteSharedGraphRelation(
  shareId: number,
  relationId: number,
): Promise<SharedGraph> {
  return http.delete<SharedGraph>(`/v1/shares/${shareId}/graph/relations/${relationId}`)
}
