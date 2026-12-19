/**
 * 图谱投影监控类型：与后端 /api/v1/admin/graph-projection 契约一致。
 */

export type GraphProjectionStatus =
  | 'NOT_INITIALIZED'
  | 'BACKFILLING'
  | 'CATCHING_UP'
  | 'READY'
  | 'DEGRADED'
  | 'REBUILDING'
  | 'FAILED'

export type GraphOutboxStatus = 'PENDING' | 'PROCESSING' | 'SUCCEEDED' | 'FAILED' | 'DEAD'

export type GraphFallbackReason = 'TRANSIENT' | 'ENGINE_ERROR' | 'EMERGENCY' | 'NOT_READY'

export interface GraphProjectionRow {
  projectId: number
  projectName: string | null
  status: GraphProjectionStatus
  backfillTaskId: number | null
  checkpointEventId: number | null
  totalNodes: number
  processedNodes: number
  totalRelations: number
  processedRelations: number
  pendingEvents: number
  failedEvents: number
  lastSyncedAt: string | null
  lastReconciledAt: string | null
  lastReconcileDiff: number | null
  readyAt: string | null
  degradedReason: string | null
  errorMessage: string | null
  updatedAt: string | null
}

export interface GraphOutboxEventRow {
  id: number
  eventId: string
  projectId: number
  aggregateType: string
  aggregateId: string
  aggregateVersion: number
  eventType: string
  batchId: string
  batchSequence: number
  batchSize: number
  payload: unknown
  status: GraphOutboxStatus
  retryCount: number
  maxRetry: number
  nextRetryAt: string | null
  errorMessage: string | null
  createdAt: string
  updatedAt: string
  processedAt: string | null
}

export interface GraphRouteLogRow {
  id: number
  projectId: number
  queryType: string
  requestedMode: string
  actualEngine: 'MYSQL' | 'NEO4J' | string
  fallback: boolean
  fallbackReason: GraphFallbackReason | string | null
  durationMs: number
  resultNodes: number
  resultEdges: number
  shadowDiffCount: number | null
  createdAt: string
}

export interface GraphReconcileResult {
  projectId: number
  totalDiff: number
  repaired: number
  remainingDiff: number
  nodeMissing: number
  nodeExtra: number
  nodeAttrMismatch: number
  relationMissing: number
  relationExtra: number
  relationAttrMismatch: number
  relationEndpointMismatch: number
  projectMismatch: number
  versionLag: number
  orphanRelations: number
  tombstoneResidual: number
  evidenceMissing: number
  selfCheckPassed: boolean
}

export interface GraphProjectionQuery {
  status?: GraphProjectionStatus | ''
  pageNum: number
  pageSize: number
}

export interface GraphOutboxEventQuery {
  status?: GraphOutboxStatus | ''
  projectId?: number | null
  pageNum: number
  pageSize: number
}

export interface GraphRouteLogQuery {
  projectId?: number | null
  pageNum: number
  pageSize: number
}

/** 全局紧急回退开关在平台参数中的键名，与后端 ConfigService 常量一致 */
export const GRAPH_EMERGENCY_FALLBACK_KEY = 'graph.emergency_fallback_to_mysql'

export const GRAPH_PROJECTION_STATUS_LABELS: Record<GraphProjectionStatus, string> = {
  NOT_INITIALIZED: '未初始化',
  BACKFILLING: '回填中',
  CATCHING_UP: '追平中',
  READY: '就绪',
  DEGRADED: '已降级',
  REBUILDING: '重建中',
  FAILED: '失败',
}

export const GRAPH_OUTBOX_STATUS_LABELS: Record<GraphOutboxStatus, string> = {
  PENDING: '待处理',
  PROCESSING: '处理中',
  SUCCEEDED: '已成功',
  FAILED: '失败重试',
  DEAD: '死信',
}

export const GRAPH_FALLBACK_REASON_LABELS: Record<string, string> = {
  TRANSIENT: '瞬时故障',
  ENGINE_ERROR: '引擎错误',
  EMERGENCY: '紧急回退',
  NOT_READY: '投影未就绪',
}
