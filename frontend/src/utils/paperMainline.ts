/**
 * 单篇论文研究主线流程图受控定义：
 * 固定五阶段框架、核心方法标记四类（+证据不足待确认）、流程连接类型。
 * 与后端 PaperMainlineService 常量保持一致。
 */
import type {
  PaperMainlineEdgeType,
  PaperMainlineEvidenceItem,
  PaperMainlineMethodMark,
  PaperMainlineStage,
} from '@/types/paperMainline'
import type { PaperGraphEvidenceItem } from '@/types/paperGraph'

export interface PaperMainlineStageDefinition {
  stage: PaperMainlineStage
  label: string
  summary: string
}

export const PAPER_MAINLINE_STAGES: readonly PaperMainlineStageDefinition[] = [
  { stage: 'PROBLEM', label: '研究问题', summary: '论文要解决的问题、研究动机与研究目标' },
  { stage: 'METHOD', label: '核心研究方法', summary: '方法、模型、算法、模块与技术方案' },
  {
    stage: 'EXPERIMENT_DESIGN',
    label: '实验设计与数据',
    summary: '实验设置、数据集、评价指标与对比方案',
  },
  { stage: 'RESULT', label: '实验结果', summary: '关键结果数值与实验发现' },
  { stage: 'CONCLUSION', label: '研究结论', summary: '作者希望通过实验支持的研究观点' },
]

export function paperMainlineStageLabel(stage: string | null | undefined): string {
  if (!stage) {
    return '未知阶段'
  }
  const normalized = stage.trim().toUpperCase()
  return PAPER_MAINLINE_STAGES.find((item) => item.stage === normalized)?.label ?? stage
}

export interface PaperMainlineMarkDefinition {
  code: PaperMainlineMethodMark
  label: string
  description: string
}

export const PAPER_MAINLINE_METHOD_MARKS: readonly PaperMainlineMarkDefinition[] = [
  { code: 'EXISTING', label: '已有方法', description: '论文沿用或基于已有研究的方法' },
  { code: 'IMPROVED', label: '本文改进', description: '在已有方法基础上调整或优化' },
  { code: 'INNOVATIVE', label: '本文创新', description: '作者提出的新模型、算法、模块或技术' },
  { code: 'COMBINED', label: '组合应用', description: '将已有方法组合形成研究方案' },
  { code: 'UNCONFIRMED', label: '证据不足待确认', description: '现有证据不足以确认方法类型' },
]

export function paperMainlineMarkLabel(mark: string | null | undefined): string {
  if (!mark) {
    return ''
  }
  const normalized = mark.trim().toUpperCase()
  return PAPER_MAINLINE_METHOD_MARKS.find((item) => item.code === normalized)?.label ?? mark
}

export function paperMainlineMarkDescription(mark: string | null | undefined): string {
  if (!mark) {
    return ''
  }
  const normalized = mark.trim().toUpperCase()
  return (
    PAPER_MAINLINE_METHOD_MARKS.find((item) => item.code === normalized)?.description ?? ''
  )
}

export function paperMainlineMarkTone(mark: string | null | undefined): string {
  switch ((mark ?? '').trim().toUpperCase()) {
    case 'INNOVATIVE':
      return 'is-innovative'
    case 'IMPROVED':
      return 'is-improved'
    case 'COMBINED':
      return 'is-combined'
    case 'EXISTING':
      return 'is-existing'
    case 'UNCONFIRMED':
      return 'is-unconfirmed'
    default:
      return ''
  }
}

export interface PaperMainlineEdgeDefinition {
  code: PaperMainlineEdgeType
  label: string
  description: string
}

export const PAPER_MAINLINE_EDGE_TYPES: readonly PaperMainlineEdgeDefinition[] = [
  { code: 'FLOW', label: '流程顺序', description: '阶段之间或阶段内的流程顺序' },
  { code: 'BRANCH', label: '分支', description: '从一个节点分出多个并列节点' },
  { code: 'MERGE', label: '汇合', description: '多个节点汇合到一个节点' },
  { code: 'VERIFY', label: '验证关联', description: '实验结果关联到它实际验证的方法或模块' },
]

export function paperMainlineEdgeLabel(edgeType: string | null | undefined): string {
  if (!edgeType) {
    return '流程顺序'
  }
  const normalized = edgeType.trim().toUpperCase()
  return PAPER_MAINLINE_EDGE_TYPES.find((item) => item.code === normalized)?.label ?? edgeType
}

/** 将研究主线证据映射为现有 PDF 定位能力所需的证据结构，复用现有证据定位与阅读器高亮 */
export function toPaperGraphEvidence(
  evidence: PaperMainlineEvidenceItem,
): PaperGraphEvidenceItem {
  return {
    id: evidence.id,
    nodeId: evidence.nodeId,
    relationId: evidence.edgeId,
    evidenceNature: evidence.evidenceNature,
    sourceKind: evidence.sourceKind,
    chunkId: evidence.chunkId,
    pageNumber: evidence.pageNumber,
    section: evidence.section,
    evidenceText: evidence.evidenceText,
    reasoning: evidence.reasoning,
    evidenceLevel: evidence.evidenceLevel,
    needsConfirmation: evidence.needsConfirmation,
  }
}
