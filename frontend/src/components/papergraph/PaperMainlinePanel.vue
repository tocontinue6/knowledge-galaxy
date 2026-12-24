<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type {
  PaperMainlineDetail,
  PaperMainlineEdgeItem,
  PaperMainlineEvidenceItem,
  PaperMainlineNodeItem,
} from '@/types/paperMainline'
import type {
  MainlineRelatedNode,
  ResearchRelationItem,
} from '@/types/referencePaper'
import {
  PAPER_MAINLINE_EDGE_TYPES,
  PAPER_MAINLINE_METHOD_MARKS,
  PAPER_MAINLINE_STAGES,
  paperMainlineEdgeLabel,
  paperMainlineMarkDescription,
  paperMainlineMarkLabel,
  paperMainlineMarkTone,
  paperMainlineStageLabel,
  toPaperGraphEvidence,
} from '@/utils/paperMainline'
import {
  PAPER_GRAPH_EVIDENCE_LEVEL_LABELS,
  PAPER_GRAPH_EVIDENCE_NATURE_LABELS,
  PAPER_GRAPH_EVIDENCE_SOURCE_LABELS,
} from '@/utils/paperGraph'
import {
  canLocatePaperGraphEvidence,
  paperGraphEvidenceLocateLabel,
} from '@/utils/paperGraphEvidence'

const props = defineProps<{
  mainline: PaperMainlineDetail | null
  selectedNode: PaperMainlineNodeItem | null
  selectedEdge: PaperMainlineEdgeItem | null
  nodeEvidences: PaperMainlineEvidenceItem[]
  edgeEvidences: PaperMainlineEvidenceItem[]
  editable: boolean
  saving: boolean
  deleting: boolean
  relatedGroup: MainlineRelatedNode | null
  relatedLoading: boolean
  relatedError: string
}>()

const emit = defineEmits<{
  'locate-evidence': [evidence: PaperMainlineEvidenceItem]
  'locate-related-evidence': [
    payload: { paperId: number; page: number | null; evidenceText: string | null; relationId: number },
  ]
  'reload-related': []
  'open-related-joint-reading': [payload: { relatedPaperId: number; nodeId: number | null }]
  'edit-node': [node: PaperMainlineNodeItem]
  'delete-node': [nodeId: number]
  'delete-edge': [edgeId: number]
  'select-node': [nodeId: number]
  'clear-edge': []
}>()

const showAllRelated = ref(false)
const selectedRelatedPaperId = ref<number | null>(null)

const relatedPapers = computed(() => props.relatedGroup?.papers ?? [])
const visibleRelatedPapers = computed(() =>
  showAllRelated.value ? relatedPapers.value : relatedPapers.value.slice(0, 3),
)
const hiddenRelatedCount = computed(() => Math.max(0, relatedPapers.value.length - 3))
const selectedRelatedPaper = computed(
  () =>
    relatedPapers.value.find((paper) => paper.relatedPaperId === selectedRelatedPaperId.value) ??
    relatedPapers.value[0] ??
    null,
)

watch(
  () => [props.selectedNode?.id ?? null, props.relatedGroup?.nodeId ?? null] as const,
  () => {
    showAllRelated.value = false
    selectedRelatedPaperId.value = relatedPapers.value[0]?.relatedPaperId ?? null
  },
  { immediate: true },
)

watch(
  () => relatedPapers.value.map((paper) => paper.relatedPaperId).join(','),
  () => {
    if (
      selectedRelatedPaperId.value !== null &&
      !relatedPapers.value.some((paper) => paper.relatedPaperId === selectedRelatedPaperId.value)
    ) {
      selectedRelatedPaperId.value = relatedPapers.value[0]?.relatedPaperId ?? null
    } else if (selectedRelatedPaperId.value === null) {
      selectedRelatedPaperId.value = relatedPapers.value[0]?.relatedPaperId ?? null
    }
  },
)

function relationConfidenceLabel(confidence: string | null): string {
  if (confidence === 'HIGH') {
    return '高置信度'
  }
  if (confidence === 'MEDIUM') {
    return '中置信度'
  }
  return '低置信度'
}

function relationConfirmLabel(status: string | null): string {
  if (status === 'CONFIRMED') {
    return '已确认'
  }
  if (status === 'REJECTED') {
    return '已驳回'
  }
  return '待确认'
}

function locateRelationEvidence(relation: ResearchRelationItem, isCore: boolean): void {
  const paperId = isCore ? (props.mainline?.paperId ?? 0) : (selectedRelatedPaper.value?.relatedPaperId ?? 0)
  const page = isCore ? relation.corePage : relation.relatedPage
  const evidenceText = isCore ? relation.coreEvidence : relation.relatedEvidence
  if (!paperId || !page) {
    return
  }
  emit('locate-related-evidence', {
    paperId,
    page,
    evidenceText,
    relationId: relation.id,
  })
}

function openRelatedJointReading(): void {
  const paper = selectedRelatedPaper.value
  if (!paper) {
    return
  }
  emit('open-related-joint-reading', {
    relatedPaperId: paper.relatedPaperId,
    nodeId: props.selectedNode?.id ?? null,
  })
}

const activeEvidences = computed(() =>
  props.selectedEdge ? props.edgeEvidences : props.nodeEvidences,
)

const nodeById = computed(() => {
  const map = new Map<number, PaperMainlineNodeItem>()
  for (const node of props.mainline?.nodes ?? []) {
    map.set(node.id, node)
  }
  return map
})

const selectedEdgeSource = computed(() =>
  props.selectedEdge ? (nodeById.value.get(props.selectedEdge.sourceNodeId) ?? null) : null,
)
const selectedEdgeTarget = computed(() =>
  props.selectedEdge ? (nodeById.value.get(props.selectedEdge.targetNodeId) ?? null) : null,
)

const relatedEdges = computed(() => {
  const node = props.selectedNode
  if (!node) {
    return []
  }
  return (props.mainline?.edges ?? []).filter(
    (edge) => edge.sourceNodeId === node.id || edge.targetNodeId === node.id,
  )
})

function evidenceNatureLabel(value: string | null | undefined): string {
  if (!value) {
    return '直接证据'
  }
  return PAPER_GRAPH_EVIDENCE_NATURE_LABELS[value.toUpperCase()] ?? value
}

function evidenceSourceLabel(value: string | null | undefined): string {
  if (!value) {
    return '原文段落'
  }
  return PAPER_GRAPH_EVIDENCE_SOURCE_LABELS[value.toUpperCase()] ?? value
}

function evidenceLevelLabel(value: string | null | undefined): string {
  if (!value) {
    return ''
  }
  return PAPER_GRAPH_EVIDENCE_LEVEL_LABELS[value.toUpperCase()] ?? value
}

function canLocate(evidence: PaperMainlineEvidenceItem): boolean {
  return canLocatePaperGraphEvidence(toPaperGraphEvidence(evidence))
}

function locateLabel(evidence: PaperMainlineEvidenceItem): string {
  return paperGraphEvidenceLocateLabel(toPaperGraphEvidence(evidence))
}

function relatedEdgeOtherTitle(edge: PaperMainlineEdgeItem): string {
  const node = props.selectedNode
  if (!node) {
    return ''
  }
  const otherId = edge.sourceNodeId === node.id ? edge.targetNodeId : edge.sourceNodeId
  return nodeById.value.get(otherId)?.title ?? `节点 #${otherId}`
}

function relatedEdgeOtherId(edge: PaperMainlineEdgeItem): number {
  const node = props.selectedNode
  if (!node) {
    return edge.sourceNodeId
  }
  return edge.sourceNodeId === node.id ? edge.targetNodeId : edge.sourceNodeId
}

function relatedEdgeDirectionLabel(edge: PaperMainlineEdgeItem): string {
  const node = props.selectedNode
  if (!node) {
    return ''
  }
  return edge.sourceNodeId === node.id ? '指向' : '来自'
}
</script>

<template>
  <div class="mainline-panel">
    <template v-if="selectedEdge">
      <div class="panel-head-row">
        <span class="panel-eyebrow">流程连接</span>
        <button type="button" class="text-btn" @click="emit('clear-edge')">返回节点</button>
      </div>
      <h3 class="panel-title">{{ paperMainlineEdgeLabel(selectedEdge.edgeType) }}</h3>
      <p class="edge-endpoints">
        <button
          v-if="selectedEdgeSource"
          type="button"
          class="node-link"
          @click="emit('select-node', selectedEdge.sourceNodeId)"
        >
          {{ selectedEdgeSource.title }}
        </button>
        <span class="edge-arrow" aria-hidden="true">→</span>
        <button
          v-if="selectedEdgeTarget"
          type="button"
          class="node-link"
          @click="emit('select-node', selectedEdge.targetNodeId)"
        >
          {{ selectedEdgeTarget.title }}
        </button>
      </p>
      <p v-if="selectedEdge.label" class="edge-label-line">
        <span class="edge-tag">{{ selectedEdge.label }}</span>
        <span v-if="selectedEdge.needsConfirmation" class="mini-badge is-pending">待确认</span>
      </p>
      <p class="panel-desc">
        {{ selectedEdge.description || '该连接暂无补充说明。' }}
      </p>
      <p v-if="selectedEdge.edgeType === 'VERIFY'" class="panel-hint">
        验证关联表示实验结果与该方法/模块存在原文依据的验证关系，不等同于因果证明。
      </p>
      <div v-if="editable" class="panel-action-row">
        <button
          type="button"
          class="danger-btn"
          :disabled="deleting"
          @click="emit('delete-edge', selectedEdge.id)"
        >
          {{ deleting ? '删除中…' : '删除连接' }}
        </button>
      </div>
      <div class="panel-section">
        <p class="panel-section-title">原文证据（{{ activeEvidences.length }}）</p>
        <p v-if="activeEvidences.length === 0" class="panel-hint">该连接未关联原文证据。</p>
        <div v-for="evidence in activeEvidences" :key="evidence.id" class="evidence-card">
          <div class="evidence-head">
            <span class="badge" :class="evidence.evidenceNature === 'INFERRED' ? 'is-inferred' : 'is-direct'">
              {{ evidenceNatureLabel(evidence.evidenceNature) }}
            </span>
            <span class="badge is-source">{{ evidenceSourceLabel(evidence.sourceKind) }}</span>
            <span v-if="evidence.pageNumber" class="badge is-page">第 {{ evidence.pageNumber }} 页</span>
            <span v-if="evidence.needsConfirmation" class="mini-badge is-pending">待确认</span>
          </div>
          <p v-if="evidence.section" class="evidence-section">章节：{{ evidence.section }}</p>
          <p v-if="evidence.evidenceText" class="evidence-text">{{ evidence.evidenceText }}</p>
          <p v-if="evidence.reasoning" class="evidence-reason">
            推理依据：{{ evidence.reasoning }}
          </p>
          <p v-if="evidence.evidenceLevel" class="evidence-section">
            证据程度：{{ evidenceLevelLabel(evidence.evidenceLevel) }}
          </p>
          <p v-if="evidence.formalEvidenceId" class="evidence-origin">
            引用现有正式图谱证据 #{{ evidence.formalEvidenceId }}
          </p>
          <button
            v-if="canLocate(evidence)"
            type="button"
            class="locate-btn"
            @click="emit('locate-evidence', evidence)"
          >
            {{ locateLabel(evidence) }}
          </button>
          <p v-else class="panel-hint">该证据缺少可定位页码，仅展示摘录。</p>
        </div>
      </div>
    </template>

    <template v-else-if="selectedNode">
      <div class="panel-head-row">
        <span class="panel-eyebrow">{{ paperMainlineStageLabel(selectedNode.stage) }}</span>
        <span v-if="selectedNode.needsConfirmation" class="mini-badge is-pending">待确认</span>
      </div>
      <h3 class="panel-title">{{ selectedNode.title }}</h3>
      <p v-if="selectedNode.methodMark" class="mark-row">
        <span class="mark-badge" :class="paperMainlineMarkTone(selectedNode.methodMark)">
          {{ paperMainlineMarkLabel(selectedNode.methodMark) }}
        </span>
        <span class="mark-desc">{{ paperMainlineMarkDescription(selectedNode.methodMark) }}</span>
      </p>
      <p v-if="selectedNode.methodMarkReason" class="panel-hint">
        标记依据：{{ selectedNode.methodMarkReason }}
      </p>
      <p class="panel-desc">{{ selectedNode.summary || '该节点暂无简要说明。' }}</p>
      <p v-if="selectedNode.content" class="node-content">{{ selectedNode.content }}</p>
      <p v-if="selectedNode.originFormalNodeId" class="panel-hint">
        来源层级图谱节点 #{{ selectedNode.originFormalNodeId }}
      </p>

      <div v-if="editable" class="panel-action-row">
        <button type="button" class="action-btn" :disabled="saving" @click="emit('edit-node', selectedNode)">
          编辑节点
        </button>
        <button
          type="button"
          class="danger-btn"
          :disabled="deleting"
          @click="emit('delete-node', selectedNode.id)"
        >
          {{ deleting ? '删除中…' : '删除节点' }}
        </button>
      </div>

      <div class="panel-section">
        <p class="panel-section-title">流程连接（{{ relatedEdges.length }}）</p>
        <p v-if="relatedEdges.length === 0" class="panel-hint">该节点暂无流程连接。</p>
        <ul v-else class="edge-list">
          <li v-for="edge in relatedEdges" :key="edge.id" class="edge-item">
            <span class="edge-type">{{ paperMainlineEdgeLabel(edge.edgeType) }}</span>
            <span class="edge-direction">{{ relatedEdgeDirectionLabel(edge) }}</span>
            <button
              type="button"
              class="node-link"
              @click="emit('select-node', relatedEdgeOtherId(edge))"
            >
              {{ relatedEdgeOtherTitle(edge) }}
            </button>
            <span v-if="edge.needsConfirmation" class="mini-badge is-pending">待确认</span>
          </li>
        </ul>
      </div>

      <div
        v-if="relatedLoading || relatedError || relatedPapers.length > 0"
        class="panel-section related-section"
      >
        <p class="panel-section-title">关联论文（{{ relatedPapers.length }}）</p>
        <p v-if="relatedLoading" class="panel-hint">正在加载该方法的关联论文…</p>
        <p v-else-if="relatedError" class="panel-hint">
          {{ relatedError }}
          <button type="button" class="text-btn" @click="emit('reload-related')">重试</button>
        </p>
        <template v-else-if="relatedPapers.length > 0">
          <p class="panel-hint">
            仅展示双方证据充分、未过期且未被驳回的研究关系；待确认关系不代表已确认结论。
          </p>
          <ul class="related-paper-list">
            <li v-for="paper in visibleRelatedPapers" :key="paper.relatedPaperId">
              <button
                type="button"
                class="related-paper-item"
                :class="{ 'is-active': selectedRelatedPaper?.relatedPaperId === paper.relatedPaperId }"
                @click="selectedRelatedPaperId = paper.relatedPaperId"
              >
                <span class="related-paper-title">
                  {{ paper.relatedPaperTitle || `论文 #${paper.relatedPaperId}` }}
                  <template v-if="paper.relatedPaperYear">（{{ paper.relatedPaperYear }}）</template>
                </span>
                <span class="related-paper-meta">
                  <span v-if="paper.primaryRelationLabel" class="badge is-page">
                    {{ paper.primaryRelationLabel }}
                  </span>
                  <span
                    class="mini-badge"
                    :class="paper.hasPendingConfirm ? 'is-pending' : 'is-confirmed'"
                  >
                    {{ paper.hasPendingConfirm ? '含待确认' : '已确认' }}
                  </span>
                  <span v-if="paper.relationCount > 1" class="badge">
                    共 {{ paper.relationCount }} 条关系
                  </span>
                </span>
                <span v-if="paper.relationSummary" class="related-paper-summary">
                  {{ paper.relationSummary }}
                </span>
              </button>
            </li>
          </ul>
          <button
            v-if="hiddenRelatedCount > 0 && !showAllRelated"
            type="button"
            class="text-btn related-more-btn"
            @click="showAllRelated = true"
          >
            查看全部（共 {{ relatedPapers.length }} 篇）
          </button>
          <button
            v-if="showAllRelated && relatedPapers.length > 3"
            type="button"
            class="text-btn related-more-btn"
            @click="showAllRelated = false"
          >
            收起
          </button>

          <div v-if="selectedRelatedPaper" class="related-detail">
            <div class="related-detail-head">
              <span class="related-detail-label">
                已选：{{ selectedRelatedPaper.relatedPaperTitle || `论文 #${selectedRelatedPaper.relatedPaperId}` }}
              </span>
              <button
                type="button"
                class="joint-reading-btn"
                title="复用已保存的研究关系进入联合阅读，不重新调用 AI 分析关系"
                @click="openRelatedJointReading"
              >
                进入联合阅读
              </button>
            </div>
            <div
              v-for="relation in selectedRelatedPaper.relations"
              :key="relation.id"
              class="related-relation-card"
            >
              <div class="related-relation-head">
                <strong>{{ relation.relationLabel }}</strong>
                <span v-if="relation.confidence" class="badge is-source">
                  {{ relationConfidenceLabel(relation.confidence) }}
                </span>
                <span
                  class="mini-badge"
                  :class="relation.confirmStatus === 'CONFIRMED' ? 'is-confirmed' : 'is-pending'"
                >
                  {{ relationConfirmLabel(relation.confirmStatus) }}
                </span>
              </div>
              <p v-if="relation.coreObject" class="related-object">
                <span>核心论文侧：</span>{{ relation.coreObject }}
              </p>
              <p v-if="relation.relatedObject" class="related-object">
                <span>关联论文侧：</span>{{ relation.relatedObject }}
              </p>
              <p class="related-explanation">{{ relation.explanation || '暂无关系说明。' }}</p>

              <div class="related-evidence-block">
                <div class="related-evidence-head">
                  <span>核心论文原文证据</span>
                  <span v-if="relation.corePage" class="badge is-page">
                    第 {{ relation.corePage }} 页
                  </span>
                  <button
                    v-if="relation.corePage"
                    type="button"
                    class="locate-btn"
                    @click="locateRelationEvidence(relation, true)"
                  >
                    定位 PDF
                  </button>
                </div>
                <p v-if="relation.coreEvidence" class="evidence-text">
                  {{ relation.coreEvidence }}
                </p>
                <p v-else class="panel-hint">缺少可展示的原文证据。</p>
              </div>

              <div class="related-evidence-block">
                <div class="related-evidence-head">
                  <span>关联论文原文证据</span>
                  <span v-if="relation.relatedPage" class="badge is-page">
                    第 {{ relation.relatedPage }} 页
                  </span>
                  <button
                    v-if="relation.relatedPage"
                    type="button"
                    class="locate-btn"
                    @click="locateRelationEvidence(relation, false)"
                  >
                    定位 PDF
                  </button>
                </div>
                <p v-if="relation.relatedEvidence" class="evidence-text">
                  {{ relation.relatedEvidence }}
                </p>
                <p v-else class="panel-hint">缺少可展示的原文证据。</p>
              </div>
            </div>
          </div>
        </template>
      </div>

      <div class="panel-section">
        <p class="panel-section-title">原文证据（{{ activeEvidences.length }}）</p>
        <p v-if="activeEvidences.length === 0" class="panel-hint">该节点未关联原文证据。</p>
        <div v-for="evidence in activeEvidences" :key="evidence.id" class="evidence-card">
          <div class="evidence-head">
            <span class="badge" :class="evidence.evidenceNature === 'INFERRED' ? 'is-inferred' : 'is-direct'">
              {{ evidenceNatureLabel(evidence.evidenceNature) }}
            </span>
            <span class="badge is-source">{{ evidenceSourceLabel(evidence.sourceKind) }}</span>
            <span v-if="evidence.pageNumber" class="badge is-page">第 {{ evidence.pageNumber }} 页</span>
            <span v-if="evidence.needsConfirmation" class="mini-badge is-pending">待确认</span>
          </div>
          <p v-if="evidence.section" class="evidence-section">章节：{{ evidence.section }}</p>
          <p v-if="evidence.evidenceText" class="evidence-text">{{ evidence.evidenceText }}</p>
          <p v-if="evidence.reasoning" class="evidence-reason">
            推理依据：{{ evidence.reasoning }}
          </p>
          <p v-if="evidence.evidenceLevel" class="evidence-section">
            证据程度：{{ evidenceLevelLabel(evidence.evidenceLevel) }}
          </p>
          <p v-if="evidence.formalEvidenceId" class="evidence-origin">
            引用现有正式图谱证据 #{{ evidence.formalEvidenceId }}
          </p>
          <button
            v-if="canLocate(evidence)"
            type="button"
            class="locate-btn"
            @click="emit('locate-evidence', evidence)"
          >
            {{ locateLabel(evidence) }}
          </button>
          <p v-else class="panel-hint">该证据缺少可定位页码，仅展示摘录。</p>
        </div>
      </div>
    </template>

    <template v-else>
      <span class="panel-eyebrow">研究主线阅读提示</span>
      <h3 class="panel-title">研究主线流程图</h3>
      <p class="panel-desc">
        按研究问题 → 核心研究方法 → 实验设计与数据 → 实验结果 → 研究结论组织，点击节点查看说明、关联与原文证据。
      </p>
      <div class="panel-section">
        <p class="panel-section-title">五个阶段</p>
        <ul class="legend-list">
          <li v-for="stage in PAPER_MAINLINE_STAGES" :key="stage.stage">
            <strong>{{ stage.label }}</strong>
            <small>{{ stage.summary }}</small>
          </li>
        </ul>
      </div>
      <div class="panel-section">
        <p class="panel-section-title">核心方法标记</p>
        <ul class="legend-list">
          <li v-for="mark in PAPER_MAINLINE_METHOD_MARKS" :key="mark.code">
            <span class="mark-badge" :class="paperMainlineMarkTone(mark.code)">{{ mark.label }}</span>
            <small>{{ mark.description }}</small>
          </li>
        </ul>
      </div>
      <div class="panel-section">
        <p class="panel-section-title">连接类型</p>
        <ul class="legend-list">
          <li v-for="edgeType in PAPER_MAINLINE_EDGE_TYPES" :key="edgeType.code">
            <strong>{{ edgeType.label }}</strong>
            <small>{{ edgeType.description }}</small>
          </li>
        </ul>
      </div>
      <p v-if="mainline && mainline.editedByUser" class="panel-hint">该版本经人工编辑。</p>
    </template>
  </div>
</template>

<style scoped>
.mainline-panel {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-height: 0;
}

.panel-head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.panel-eyebrow {
  font-family: var(--font-family-mono);
  font-size: var(--font-size-2xs);
  letter-spacing: 0.12em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.panel-title {
  margin: 0;
  font-size: var(--font-size-lg);
  font-weight: 600;
  line-height: 1.4;
  color: var(--color-text-primary);
}

.panel-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: 1.6;
  color: var(--color-text-secondary);
}

.panel-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: 1.5;
  color: var(--color-text-tertiary);
}

.node-content {
  margin: 0;
  padding: 10px 12px;
  font-size: var(--font-size-sm);
  line-height: 1.65;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.panel-section {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-top: 10px;
  border-top: 1px solid var(--color-border);
}

.panel-section-title {
  margin: 0;
  font-size: var(--font-size-xs);
  font-weight: 600;
  color: var(--color-text-secondary);
}

.mini-badge.is-confirmed {
  color: var(--color-primary-active);
  background-color: var(--color-primary-soft);
}

.related-paper-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.related-paper-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  width: 100%;
  padding: 8px 10px;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.related-paper-item:hover {
  border-color: var(--color-primary-light-3);
}

.related-paper-item.is-active {
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary);
}

.related-paper-title {
  font-size: var(--font-size-xs);
  font-weight: 600;
  line-height: 1.5;
  color: var(--color-text-primary);
}

.related-paper-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  align-items: center;
}

.related-paper-summary {
  font-size: var(--font-size-2xs);
  line-height: 1.5;
  color: var(--color-text-secondary);
}

.related-more-btn {
  align-self: flex-start;
}

.related-detail {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.related-detail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.related-detail-label {
  min-width: 0;
  overflow: hidden;
  font-size: var(--font-size-xs);
  font-weight: 600;
  color: var(--color-text-secondary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.joint-reading-btn {
  flex-shrink: 0;
  padding: 4px 10px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  line-height: 1.4;
  color: var(--color-secondary);
  cursor: pointer;
  background-color: var(--color-primary-soft);
  border: 1px solid var(--color-primary-light-5);
  border-radius: var(--radius-md);
  transition: all 0.15s ease;
}

.joint-reading-btn:hover {
  color: #ffffff;
  background-color: var(--color-primary);
  border-color: var(--color-primary);
}

.related-relation-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 10px;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.related-relation-head {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  font-size: var(--font-size-xs);
  color: var(--color-text-primary);
}

.related-object {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: 1.5;
  color: var(--color-text-primary);
}

.related-object span {
  font-weight: 600;
  color: var(--color-text-secondary);
}

.related-explanation {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-secondary);
}

.related-evidence-block {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.related-evidence-head {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  font-size: var(--font-size-2xs);
  font-weight: 600;
  color: var(--color-text-secondary);
}

.panel-action-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.action-btn,
.danger-btn,
.locate-btn,
.text-btn {
  padding: 4px 10px;
  font-size: var(--font-size-xs);
  line-height: 1.4;
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  color: var(--color-text-secondary);
  transition: all 0.15s ease;
}

.action-btn:hover,
.text-btn:hover {
  color: var(--color-text-primary);
  border-color: var(--color-border-strong, var(--color-border));
}

.danger-btn {
  border-color: var(--color-danger);
  color: var(--color-danger);
}

.danger-btn:disabled,
.action-btn:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.locate-btn {
  align-self: flex-start;
  color: var(--color-primary);
  border-color: var(--color-primary-light-5, var(--color-primary));
}

.text-btn {
  padding: 2px 8px;
  border: 0;
  color: var(--color-primary);
  background-color: transparent;
}

.mark-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin: 0;
}

.mark-badge {
  display: inline-flex;
  flex: none;
  align-items: center;
  padding: 0 6px;
  font-size: var(--font-size-2xs);
  font-weight: var(--font-weight-medium);
  line-height: 16px;
  white-space: nowrap;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.mark-badge.is-unconfirmed {
  color: var(--color-warning);
  background-color: var(--color-bg-surface);
  border-color: var(--color-warning);
  border-style: dashed;
}

.mark-desc {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.mini-badge {
  display: inline-flex;
  align-items: center;
  padding: 0 6px;
  font-size: 10px;
  line-height: 16px;
  border-radius: var(--radius-pill);
}

.mini-badge.is-pending {
  color: var(--color-warning);
  background-color: var(--color-bg-surface);
  border: 1px dashed var(--color-warning);
}

.edge-endpoints {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin: 0;
  font-size: var(--font-size-sm);
}

.edge-arrow {
  color: var(--color-text-tertiary);
}

.node-link {
  padding: 0;
  font-size: var(--font-size-sm);
  color: var(--color-primary);
  cursor: pointer;
  background: none;
  border: 0;
  text-align: left;
}

.node-link:hover {
  text-decoration: underline;
}

.edge-label-line {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0;
}

.edge-tag {
  padding: 1px 8px;
  font-size: var(--font-size-2xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-pill);
}

.edge-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.edge-item {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 5px;
  font-size: var(--font-size-xs);
}

.edge-type {
  padding: 0 6px;
  line-height: 16px;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-pill);
}

.edge-direction {
  color: var(--color-text-tertiary);
}

.evidence-card {
  display: flex;
  flex-direction: column;
  gap: 5px;
  padding: 9px 10px;
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.evidence-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 5px;
}

.badge {
  display: inline-flex;
  align-items: center;
  padding: 0 6px;
  font-size: 10px;
  line-height: 16px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--color-border);
  color: var(--color-text-secondary);
}

.badge.is-direct {
  color: var(--color-success);
  background-color: var(--color-success-soft);
  border-color: #bcd9c9;
}

.badge.is-inferred {
  color: var(--color-ai-text);
  background-color: var(--color-ai-soft);
  border-color: var(--color-ai-border);
}

.badge.is-page {
  color: var(--color-info);
  background-color: var(--color-info-soft);
  border-color: #c5d5e5;
}

.evidence-section,
.evidence-origin {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.evidence-text {
  margin: 0;
  padding-left: 8px;
  font-size: var(--font-size-sm);
  line-height: 1.6;
  color: var(--color-text-primary);
  border-left: 2px solid var(--color-border-strong, var(--color-border));
  white-space: pre-wrap;
}

.evidence-reason {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: 1.55;
  color: var(--color-text-secondary);
}

.legend-list {
  display: flex;
  flex-direction: column;
  gap: 7px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.legend-list li {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.legend-list small {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
