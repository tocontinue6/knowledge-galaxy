import type { PaperGraphEvidenceItem } from '@/types/paperGraph'

/** 通过 URL 传给阅读器的证据摘录上限，避免 query 过长；仅用于文本层真实匹配 */
export const PAPER_GRAPH_EVIDENCE_QUOTE_LIMIT = 160

export interface PaperGraphEvidenceReaderTarget {
  name: 'literature-read'
  params: { paperId: string }
  query: Record<string, string>
}

export function canLocatePaperGraphEvidence(
  evidence: PaperGraphEvidenceItem | null | undefined,
): boolean {
  return typeof evidence?.pageNumber === 'number' && evidence.pageNumber > 0
}

export function paperGraphEvidenceLocateLabel(evidence: PaperGraphEvidenceItem): string {
  if (evidence.needsConfirmation) {
    return '定位到 PDF 页码'
  }
  return '定位到 PDF 原文'
}

/**
 * 生成从图谱证据跳转到阅读器的目标位置。
 * 页码缺失时返回 null，界面不提供伪造定位；待确认证据只传页码、不传高亮摘录。
 */
export function buildPaperGraphEvidenceReaderTarget(
  evidence: PaperGraphEvidenceItem,
  paperId: number,
  projectId: number,
  options?: { fromGlobal?: boolean },
): PaperGraphEvidenceReaderTarget | null {
  if (!Number.isFinite(paperId) || paperId <= 0 || !canLocatePaperGraphEvidence(evidence)) {
    return null
  }
  const query: Record<string, string> = {
    page: String(evidence.pageNumber),
    evidence: String(evidence.id),
    nature: evidence.evidenceNature || 'DIRECT',
    sourceKind: evidence.sourceKind || 'PARAGRAPH',
    from: 'paper-graph',
  }
  if (options?.fromGlobal) {
    query.fromGlobal = '1'
  }
  if (projectId > 0) {
    query.projectId = String(projectId)
  }
  if (evidence.needsConfirmation) {
    query.pending = '1'
  } else {
    const quote = (evidence.evidenceText ?? '').trim().slice(0, PAPER_GRAPH_EVIDENCE_QUOTE_LIMIT)
    if (quote) {
      query.quote = quote
    }
  }
  return {
    name: 'literature-read',
    params: { paperId: String(paperId) },
    query,
  }
}
