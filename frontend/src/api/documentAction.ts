import { http } from '@/request/http'
import type { DocumentActionPayload, DocumentActionResult } from '@/types/documentAction'

/**
 * 发起文档动作：同步动作（选区提问）返回 runId，订阅 /v1/agent/runs/{runId}/events；
 * 后台动作（总结全文）返回 taskId，任务中心轮询进度；cached 为真时直接使用 artifactId。
 */
export function createDocumentAction(payload: DocumentActionPayload): Promise<DocumentActionResult> {
  return http.post<DocumentActionResult>('/v1/agent/document-actions', payload)
}
