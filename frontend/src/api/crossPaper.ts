import { http } from '@/request/http'
import type {
  CompareAnalysisResult,
  CrossPaperMatchTask,
  CrossPaperRelatedPapers,
  JointReadingData,
} from '@/types/crossPaper'

/** 获取节点关联的其他论文与相关度；尚未匹配时后端自动触发增量匹配 */
export function fetchCrossPaperRelated(
  projectId: number,
  paperId: number,
  nodeId: number,
): Promise<CrossPaperRelatedPapers> {
  return http.get<CrossPaperRelatedPapers>(`/v1/projects/${projectId}/cross-paper/related`, {
    paperId,
    nodeId,
  })
}

/** 联合阅读数据：选中论文中当前知识实体的原文证据页码与位置 */
export function fetchJointReading(
  projectId: number,
  paperId: number,
  nodeId: number,
  paperIds: number[],
): Promise<JointReadingData> {
  return http.get<JointReadingData>(`/v1/projects/${projectId}/cross-paper/joint-reading`, {
    paperId,
    nodeId,
    paperIds: paperIds.join(','),
  })
}

/** AI 多论文原文对照分析（仅基于已定位证据） */
export function requestCrossPaperCompareAnalysis(
  projectId: number,
  payload: { paperId: number; nodeId: number; paperIds: number[] },
): Promise<CompareAnalysisResult> {
  return http.post<CompareAnalysisResult>(
    `/v1/projects/${projectId}/cross-paper/compare-analysis`,
    payload,
  )
}

/** 手动发起跨论文知识关联匹配任务（传 paperId 时只处理该论文增量） */
export function requestCrossPaperMatch(
  projectId: number,
  paperId?: number,
): Promise<CrossPaperMatchTask> {
  return http.post<CrossPaperMatchTask>(
    `/v1/projects/${projectId}/cross-paper/match`,
    paperId ? { paperId } : {},
  )
}
