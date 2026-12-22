<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import PaperGraphFormDialog from './PaperGraphFormDialog.vue'
import type {
  PaperGraphDetail,
  PaperGraphEvidenceItem,
  PaperGraphEvidencePayload,
  PaperGraphNodeItem,
  PaperGraphNodeUpdatePayload,
  PaperGraphSemanticRelationItem,
} from '@/types/paperGraph'
import {
  PAPER_GRAPH_EVIDENCE_LEVEL_LABELS,
  PAPER_GRAPH_EVIDENCE_NATURE_LABELS,
  PAPER_GRAPH_EVIDENCE_SOURCE_LABELS,
  PAPER_GRAPH_METHOD_NATURE_LABELS,
  paperGraphBoardKeyFromCode,
  paperGraphBoardLabelFromCode,
  paperGraphClaimNatureLabel,
  paperGraphKnowledgeTypeLabel,
  paperGraphKnowledgeTypesForBoard,
  paperGraphMethodNatureLabel,
  paperGraphRequiresMethodNature,
} from '@/utils/paperGraph'
import {
  buildPaperGraphNodeDetail,
  type DetailNodeRef,
  type NamedEntry,
} from '@/utils/paperGraphDetail'
import {
  canLocatePaperGraphEvidence,
  paperGraphEvidenceLocateLabel,
} from '@/utils/paperGraphEvidence'

interface DetailDisplayItem {
  key: string
  title: string
  description: string
  nodeId: number | null
  typeLabel: string
}

const props = defineProps<{
  node: PaperGraphNodeItem
  graph: PaperGraphDetail | null
  evidences: PaperGraphEvidenceItem[]
  relations: PaperGraphSemanticRelationItem[]
  expanded: boolean
  hasChildren: boolean
  reviewing?: boolean
  editable?: boolean
  saving?: boolean
  deleting?: boolean
  showView?: boolean
}>()

const emit = defineEmits<{
  (event: 'select-node', nodeId: number): void
  (event: 'toggle-branch', nodeId: number): void
  (event: 'locate-evidence', evidence: PaperGraphEvidenceItem): void
  (event: 'confirm-node', nodeId: number): void
  (event: 'update-node', payload: PaperGraphNodeUpdatePayload): void
  (event: 'delete-node', nodeId: number): void
  (event: 'update-evidence', evidenceId: number, payload: PaperGraphEvidencePayload): void
  (event: 'delete-evidence', evidenceId: number): void
  (event: 'view-node', nodeId: number): void
}>()

const modelView = ref<'composition' | 'workflow'>('composition')
const editing = ref(false)
const editTitle = ref('')
const editSummary = ref('')
const editContent = ref('')
const editKnowledgeType = ref('')
const editClaimNature = ref('AUTHOR_EXPLICIT')
const editMethodNature = ref('')
const editingEvidenceId = ref<number | null>(null)
const evidenceForm = ref({
  evidenceNature: 'DIRECT',
  sourceKind: 'PARAGRAPH',
  pageNumber: '',
  section: '',
  evidenceText: '',
  reasoning: '',
  evidenceLevel: '',
})

const knowledgeTypeOptions = computed(() => {
  const options = paperGraphKnowledgeTypesForBoard(props.node.board)
  if (props.node.knowledgeType && !options.includes(props.node.knowledgeType)) {
    return [props.node.knowledgeType, ...options]
  }
  return options
})
const methodNatureRequired = computed(() => paperGraphRequiresMethodNature(editKnowledgeType.value))
const evidenceDialogVisible = computed({
  get: () => editingEvidenceId.value !== null,
  set: (value: boolean) => {
    if (!value) {
      editingEvidenceId.value = null
    }
  },
})

watch(
  () => props.node,
  () => {
    editing.value = false
    editingEvidenceId.value = null
  },
)

watch(
  () => props.evidences,
  () => {
    editingEvidenceId.value = null
  },
)

function startNodeEdit(): void {
  editTitle.value = props.node.title ?? ''
  editSummary.value = props.node.summary ?? ''
  editContent.value = props.node.content ?? ''
  editKnowledgeType.value = props.node.knowledgeType ?? ''
  editClaimNature.value = props.node.claimNature ?? 'AUTHOR_EXPLICIT'
  editMethodNature.value = props.node.methodNature ?? ''
  editing.value = true
}

function saveNodeEdit(): void {
  const title = editTitle.value.trim()
  if (!title) {
    ElMessage.warning('节点标题不能为空')
    return
  }
  if (methodNatureRequired.value && !editMethodNature.value) {
    ElMessage.warning('请选择方法性质')
    return
  }
  emit('update-node', {
    title,
    summary: editSummary.value.trim() || null,
    content: editContent.value.trim() || null,
    knowledgeType: editKnowledgeType.value,
    claimNature: editClaimNature.value,
    methodNature: methodNatureRequired.value ? editMethodNature.value : null,
    needsConfirmation: false,
  })
}

function startEvidenceEdit(evidence: PaperGraphEvidenceItem): void {
  editingEvidenceId.value = evidence.id
  evidenceForm.value = {
    evidenceNature: evidence.evidenceNature ?? 'DIRECT',
    sourceKind: evidence.sourceKind ?? 'PARAGRAPH',
    pageNumber: evidence.pageNumber === null || evidence.pageNumber === undefined ? '' : String(evidence.pageNumber),
    section: evidence.section ?? '',
    evidenceText: evidence.evidenceText ?? '',
    reasoning: evidence.reasoning ?? '',
    evidenceLevel: evidence.evidenceLevel ?? '',
  }
}

function saveEvidenceEdit(): void {
  const evidenceId = editingEvidenceId.value
  if (evidenceId === null) {
    return
  }
  const rawPage = String(evidenceForm.value.pageNumber).trim()
  let pageNumber: number | null = null
  if (rawPage) {
    const parsed = Number(rawPage)
    if (!Number.isInteger(parsed) || parsed < 1) {
      ElMessage.warning('证据页码必须为正整数')
      return
    }
    pageNumber = parsed
  }
  emit('update-evidence', evidenceId, {
    evidenceNature: evidenceForm.value.evidenceNature,
    sourceKind: evidenceForm.value.sourceKind,
    pageNumber,
    section: evidenceForm.value.section.trim() || null,
    evidenceText: evidenceForm.value.evidenceText.trim() || null,
    reasoning: evidenceForm.value.reasoning.trim() || null,
    evidenceLevel: evidenceForm.value.evidenceLevel || null,
    needsConfirmation: false,
  })
}

const detail = computed(() => buildPaperGraphNodeDetail(props.node, props.graph))

const boardLabel = computed(() => paperGraphBoardLabelFromCode(props.node.board))
const boardToneClass = computed(() => {
  const key = paperGraphBoardKeyFromCode(props.node.board)
  return key ? `tone-${key}` : ''
})
const branchActionLabel = computed(() => (props.expanded ? '折叠该分支' : '展开该分支'))

const algorithmSteps = computed<DetailDisplayItem[]>(() =>
  mergeDetailItems(detail.value.algorithm?.steps ?? [], detail.value.algorithm?.stepNodes ?? []),
)
const algorithmMechanisms = computed<DetailDisplayItem[]>(() =>
  mergeDetailItems(
    detail.value.algorithm?.mechanisms ?? [],
    detail.value.algorithm?.mechanismNodes ?? [],
  ),
)
const theoryConcepts = computed<DetailDisplayItem[]>(() =>
  mergeDetailItems(detail.value.theory?.concepts ?? [], detail.value.theory?.conceptNodes ?? []),
)
const theoryApplications = computed<DetailDisplayItem[]>(() =>
  mergeDetailItems(
    detail.value.theory?.applications ?? [],
    detail.value.theory?.applicationNodes ?? [],
  ),
)
const theoryDerivation = computed<DetailDisplayItem[]>(() =>
  mergeDetailItems(detail.value.theory?.derivation ?? [], []),
)
const dataPipeline = computed<DetailDisplayItem[]>(() =>
  mergeDetailItems(
    detail.value.data?.pipeline ?? [],
    detail.value.data?.operationNodes ?? [],
  ),
)
const dataParameters = computed<DetailDisplayItem[]>(() =>
  mergeDetailItems(detail.value.data?.parameters ?? [], []),
)
const dataChanges = computed<DetailDisplayItem[]>(() =>
  mergeDetailItems(detail.value.data?.dataChanges ?? [], []),
)

function mergeDetailItems(entries: NamedEntry[], refs: DetailNodeRef[]): DetailDisplayItem[] {
  const items: DetailDisplayItem[] = entries.map((entry, index) => ({
    key: `entry-${index}`,
    title: entry.title,
    description: entry.description,
    nodeId: null,
    typeLabel: '',
  }))
  for (const item of refs) {
    const matchIndex = items.findIndex(
      (entry) =>
        entry.nodeId === null &&
        (entry.title === item.title ||
          entry.title.includes(item.title) ||
          item.title.includes(entry.title)),
    )
    if (matchIndex >= 0) {
      const matched = items[matchIndex]
      items[matchIndex] = {
        ...matched,
        nodeId: item.nodeId,
        typeLabel: item.typeLabel,
        description: matched.description || item.note || '',
      }
    } else {
      items.push({
        key: `ref-${item.nodeId ?? item.title}`,
        title: item.title,
        description: item.note ?? '',
        nodeId: item.nodeId,
        typeLabel: item.typeLabel,
      })
    }
  }
  return items
}

function selectNode(nodeId: number | null): void {
  if (nodeId === null) {
    return
  }
  emit('select-node', nodeId)
}

function evidenceNatureLabel(nature: string | null | undefined): string {
  if (!nature) {
    return ''
  }
  return PAPER_GRAPH_EVIDENCE_NATURE_LABELS[nature] ?? nature
}

function evidenceSourceLabel(kind: string | null | undefined): string {
  if (!kind) {
    return ''
  }
  return PAPER_GRAPH_EVIDENCE_SOURCE_LABELS[kind] ?? kind
}

function evidenceLevelLabel(level: string | null | undefined): string {
  if (!level) {
    return ''
  }
  return PAPER_GRAPH_EVIDENCE_LEVEL_LABELS[level] ?? level
}

function evidenceLocation(evidence: PaperGraphEvidenceItem): string {
  const parts: string[] = []
  if (evidence.pageNumber) {
    parts.push(`第 ${evidence.pageNumber} 页`)
  }
  if (evidence.section) {
    parts.push(evidence.section)
  }
  if (evidence.sourceKind) {
    parts.push(evidenceSourceLabel(evidence.sourceKind))
  }
  return parts.join(' · ')
}
</script>

<template>
  <div class="node-panel">
    <div class="panel-title-row">
      <div class="panel-title-main">
        <h3 class="panel-title">{{ node.title }}</h3>
        <button
          v-if="showView"
          type="button"
          class="view-btn"
          title="对比单篇原文，或与项目中其他论文联合对照阅读"
          @click="emit('view-node', node.id)"
        >
          <svg class="view-btn-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path
              d="M1.8 8s2.3-4 6.2-4 6.2 4 6.2 4-2.3 4-6.2 4-6.2-4-6.2-4Z"
              stroke="currentColor"
              stroke-width="1.3"
              stroke-linejoin="round"
            />
            <circle cx="8" cy="8" r="1.8" stroke="currentColor" stroke-width="1.3" />
          </svg>
          对比
        </button>
      </div>
      <span
        v-if="detail.typeLabel && detail.typeLabel !== boardLabel"
        class="panel-tag"
        :class="boardToneClass"
      >
        {{ detail.typeLabel }}
      </span>
    </div>
      <div class="panel-badges">
        <span v-if="boardLabel" class="panel-chip">{{ boardLabel }}</span>
        <span v-if="node.methodNature" class="panel-chip">
          {{ paperGraphMethodNatureLabel(node.methodNature) }}
        </span>
        <span class="panel-chip" :class="{ 'is-ai': node.claimNature === 'AI_ANALYSIS' }">
          {{ paperGraphClaimNatureLabel(node.claimNature) }}
        </span>
        <span v-if="detail.layer" class="panel-chip is-layer" :class="`is-${detail.layer.key}`">
          {{ detail.layer.label }}
        </span>
        <span v-if="node.needsConfirmation && editable" class="mini-badge is-pending">待确认</span>
      </div>
      <div v-if="detail.layer" class="experiment-layer" :class="`is-${detail.layer.key}`">
        <span class="experiment-layer-label">{{ detail.layer.label }}</span>
        <span>{{ detail.layer.description }}</span>
      </div>
      <div v-if="editable" class="edit-actions-bar">
        <button type="button" class="panel-action" @click="startNodeEdit">编辑节点</button>
        <button
          type="button"
          class="panel-action"
          :disabled="deleting"
          @click="emit('delete-node', node.id)"
        >
          {{ deleting ? '删除中…' : '删除节点' }}
        </button>
        <button
          v-if="node.needsConfirmation"
          type="button"
          class="confirm-btn"
          :disabled="reviewing"
          @click="emit('confirm-node', node.id)"
        >
          {{ reviewing ? '确认中…' : '确认无误' }}
        </button>
      </div>
      <p v-if="node.summary" class="panel-summary">{{ node.summary }}</p>

      <!-- 模型：组成结构 / 工作流程 -->
      <template v-if="detail.kind === 'model' && detail.model">
        <section class="detail-block">
          <p class="panel-section-title">模型基本信息</p>
          <dl v-if="detail.model.inputs || detail.model.outputs" class="kv-list">
            <div v-if="detail.model.inputs">
              <dt>输入</dt>
              <dd>{{ detail.model.inputs }}</dd>
            </div>
            <div v-if="detail.model.outputs">
              <dt>输出</dt>
              <dd>{{ detail.model.outputs }}</dd>
            </div>
          </dl>
          <p class="panel-section-title">模型组织视图</p>
          <div class="view-switch" role="tablist" aria-label="模型组织视图">
            <button
              type="button"
              role="tab"
              class="view-switch-btn"
              :class="{ 'is-active': modelView === 'composition' }"
              :aria-selected="modelView === 'composition'"
              @click="modelView = 'composition'"
            >
              组成结构
            </button>
            <button
              type="button"
              role="tab"
              class="view-switch-btn"
              :class="{ 'is-active': modelView === 'workflow' }"
              :aria-selected="modelView === 'workflow'"
              @click="modelView = 'workflow'"
            >
              工作流程
            </button>
          </div>
          <p class="panel-hint">两种视图引用同一批模块节点与证据，只改变组织方式。</p>

          <template v-if="modelView === 'composition'">
            <ul v-if="detail.model.composition.length" class="detail-list">
              <li v-for="(item, index) in detail.model.composition" :key="`${item.key}-${index}`">
                <button
                  v-if="item.nodeId !== null"
                  type="button"
                  class="link-btn"
                  @click="selectNode(item.nodeId)"
                >
                  {{ item.title }}
                </button>
                <span v-else class="detail-item-title">{{ item.title }}</span>
                <span v-if="item.role" class="detail-item-desc">{{ item.role }}</span>
              </li>
            </ul>
            <p v-else class="panel-hint">论文未明确给出模型组成模块。</p>
          </template>

          <template v-else>
            <ol v-if="detail.model.workflow.length" class="workflow-list">
              <li v-for="step in detail.model.workflow" :key="`${step.order}-${step.step}`">
                <div class="workflow-head">
                  <span class="workflow-order">{{ step.order }}</span>
                  <span class="workflow-title">{{ step.step }}</span>
                </div>
                <div v-if="step.moduleId !== null || step.moduleTitle" class="workflow-module">
                  <span>关联模块：</span>
                  <button
                    v-if="step.moduleId !== null"
                    type="button"
                    class="link-btn"
                    @click="selectNode(step.moduleId)"
                  >
                    {{ step.moduleTitle || '查看模块' }}
                  </button>
                  <span v-else>{{ step.moduleTitle }}</span>
                </div>
                <p v-if="step.description" class="detail-item-desc">{{ step.description }}</p>
              </li>
            </ol>
            <p v-else class="panel-hint">论文未明确给出模型工作流程步骤。</p>
          </template>
        </section>

        <section class="detail-block">
          <p class="panel-section-title">实验验证（{{ detail.model.verifications.length }}）</p>
          <div v-if="detail.model.verifications.length" class="verify-list">
            <div
              v-for="verification in detail.model.verifications"
              :key="verification.experimentId"
              class="verify-card"
            >
              <div class="verify-head">
                <button
                  type="button"
                  class="verify-title"
                  @click="selectNode(verification.experimentId)"
                >
                  {{ verification.experimentTitle }}
                </button>
                <span
                  v-if="!verification.direct && verification.inheritedFrom"
                  class="mini-badge"
                >
                  经所属模型
                </span>
              </div>
              <div v-if="verification.labels.length" class="verify-tags">
                <span v-for="label in verification.labels" :key="label" class="mini-badge is-related">
                  {{ label }}
                </span>
              </div>
              <p v-if="verification.experimentType || verification.purpose" class="verify-meta">
                {{ [verification.experimentType, verification.purpose].filter(Boolean).join(' · ') }}
              </p>
              <p v-for="desc in verification.descriptions" :key="desc" class="verify-desc">
                {{ desc }}
              </p>
              <p v-if="verification.findingSummary" class="verify-desc">
                实验发现：{{ verification.findingSummary }}
              </p>
              <ul v-if="verification.resultSummaries.length" class="verify-results">
                <li v-for="line in verification.resultSummaries" :key="line">{{ line }}</li>
              </ul>
              <p
                v-for="text in verification.evidenceTexts"
                :key="text"
                class="evidence-text is-compact"
              >
                {{ text }}
              </p>
            </div>
          </div>
          <p v-else class="panel-hint">暂未发现与该模型关联的实验验证记录。</p>
        </section>
      </template>

      <!-- 模型模块 -->
      <template v-else-if="detail.kind === 'module' && detail.module">
        <section class="detail-block">
          <p class="panel-section-title">模块信息</p>
          <dl class="kv-list">
            <div v-if="detail.module.role">
              <dt>作用</dt>
              <dd>{{ detail.module.role }}</dd>
            </div>
            <div v-if="detail.module.inputs">
              <dt>输入</dt>
              <dd>{{ detail.module.inputs }}</dd>
            </div>
            <div v-if="detail.module.outputs">
              <dt>输出</dt>
              <dd>{{ detail.module.outputs }}</dd>
            </div>
            <div v-if="detail.module.parentModel">
              <dt>所属模型</dt>
              <dd>
                <button
                  v-if="detail.module.parentModel.nodeId !== null"
                  type="button"
                  class="link-btn"
                  @click="selectNode(detail.module.parentModel.nodeId)"
                >
                  {{ detail.module.parentModel.title }}
                </button>
                <span v-else>{{ detail.module.parentModel.title }}</span>
              </dd>
            </div>
          </dl>
        </section>

        <section class="detail-block">
          <p class="panel-section-title">上下游模块</p>
          <div class="ref-row">
            <span class="ref-label">上游</span>
            <div class="ref-list">
              <template v-if="detail.module.upstream.length">
                <template v-for="item in detail.module.upstream" :key="item.nodeId ?? item.title">
                  <button
                    v-if="item.nodeId !== null"
                    type="button"
                    class="link-chip"
                    @click="selectNode(item.nodeId)"
                  >
                    {{ item.title }}
                  </button>
                  <span v-else class="detail-chip">{{ item.title }}</span>
                </template>
              </template>
              <span v-else class="panel-hint">论文未明确说明</span>
            </div>
          </div>
          <div class="ref-row">
            <span class="ref-label">下游</span>
            <div class="ref-list">
              <template v-if="detail.module.downstream.length">
                <template v-for="item in detail.module.downstream" :key="item.nodeId ?? item.title">
                  <button
                    v-if="item.nodeId !== null"
                    type="button"
                    class="link-chip"
                    @click="selectNode(item.nodeId)"
                  >
                    {{ item.title }}
                  </button>
                  <span v-else class="detail-chip">{{ item.title }}</span>
                </template>
              </template>
              <span v-else class="panel-hint">论文未明确说明</span>
            </div>
          </div>
        </section>

        <section class="detail-block">
          <p class="panel-section-title">在实验中的作用</p>
          <p v-if="detail.module.experimentRole" class="detail-paragraph">
            {{ detail.module.experimentRole }}
          </p>
          <div v-if="detail.module.verifications.length" class="verify-list">
            <div
              v-for="verification in detail.module.verifications"
              :key="verification.experimentId"
              class="verify-card"
            >
              <div class="verify-head">
                <button
                  type="button"
                  class="verify-title"
                  @click="selectNode(verification.experimentId)"
                >
                  {{ verification.experimentTitle }}
                </button>
                <span
                  v-if="!verification.direct && verification.inheritedFrom"
                  class="mini-badge"
                >
                  经所属模型
                </span>
              </div>
              <div v-if="verification.labels.length" class="verify-tags">
                <span v-for="label in verification.labels" :key="label" class="mini-badge is-related">
                  {{ label }}
                </span>
              </div>
              <p v-for="desc in verification.descriptions" :key="desc" class="verify-desc">
                {{ desc }}
              </p>
              <ul v-if="verification.resultSummaries.length" class="verify-results">
                <li v-for="line in verification.resultSummaries" :key="line">{{ line }}</li>
              </ul>
            </div>
          </div>
          <p v-else-if="!detail.module.experimentRole" class="panel-hint">
            暂未记录该模块对应的实验验证或实验作用。
          </p>
        </section>
      </template>

      <!-- 算法 -->
      <template v-else-if="detail.kind === 'algorithm' && detail.algorithm">
        <section class="detail-block">
          <p class="panel-section-title">核心步骤（{{ algorithmSteps.length }}）</p>
          <ul v-if="algorithmSteps.length" class="detail-list">
            <li v-for="item in algorithmSteps" :key="item.key">
              <button
                v-if="item.nodeId !== null"
                type="button"
                class="link-btn"
                @click="selectNode(item.nodeId)"
              >
                {{ item.title }}
              </button>
              <span v-else class="detail-item-title">{{ item.title }}</span>
              <span v-if="item.description" class="detail-item-desc">{{ item.description }}</span>
            </li>
          </ul>
          <p v-else class="panel-hint">论文未明确给出算法核心步骤。</p>
        </section>
        <section class="detail-block">
          <p class="panel-section-title">关键机制（{{ algorithmMechanisms.length }}）</p>
          <ul v-if="algorithmMechanisms.length" class="detail-list">
            <li v-for="item in algorithmMechanisms" :key="item.key">
              <button
                v-if="item.nodeId !== null"
                type="button"
                class="link-btn"
                @click="selectNode(item.nodeId)"
              >
                {{ item.title }}
              </button>
              <span v-else class="detail-item-title">{{ item.title }}</span>
              <span v-if="item.description" class="detail-item-desc">{{ item.description }}</span>
            </li>
          </ul>
          <p v-else class="panel-hint">论文未明确给出关键机制。</p>
        </section>
        <section
          v-if="detail.algorithm.formula || detail.algorithm.pseudocode || detail.algorithm.complexity"
          class="detail-block"
        >
          <p class="panel-section-title">公式与实现细节</p>
          <div v-if="detail.algorithm.formula" class="code-block">
            <span class="code-label">公式</span>
            <pre>{{ detail.algorithm.formula }}</pre>
          </div>
          <div v-if="detail.algorithm.pseudocode" class="code-block">
            <span class="code-label">伪代码</span>
            <pre>{{ detail.algorithm.pseudocode }}</pre>
          </div>
          <dl v-if="detail.algorithm.complexity" class="kv-list">
            <div>
              <dt>复杂度</dt>
              <dd>{{ detail.algorithm.complexity }}</dd>
            </div>
          </dl>
        </section>
      </template>

      <!-- 理论 -->
      <template v-else-if="detail.kind === 'theory' && detail.theory">
        <section class="detail-block">
          <p class="panel-section-title">核心概念（{{ theoryConcepts.length }}）</p>
          <ul v-if="theoryConcepts.length" class="detail-list">
            <li v-for="item in theoryConcepts" :key="item.key">
              <button
                v-if="item.nodeId !== null"
                type="button"
                class="link-btn"
                @click="selectNode(item.nodeId)"
              >
                {{ item.title }}
              </button>
              <span v-else class="detail-item-title">{{ item.title }}</span>
              <span v-if="item.description" class="detail-item-desc">{{ item.description }}</span>
            </li>
          </ul>
          <p v-else class="panel-hint">论文未明确给出理论核心概念。</p>
        </section>
        <section class="detail-block">
          <p class="panel-section-title">推导依据</p>
          <ul v-if="theoryDerivation.length" class="detail-list">
            <li v-for="item in theoryDerivation" :key="item.key">
              <span class="detail-item-title">{{ item.title }}</span>
              <span v-if="item.description" class="detail-item-desc">{{ item.description }}</span>
            </li>
          </ul>
          <p v-else class="panel-hint">论文未明确给出推导依据。</p>
        </section>
        <section class="detail-block">
          <p class="panel-section-title">论文中的应用（{{ theoryApplications.length }}）</p>
          <ul v-if="theoryApplications.length" class="detail-list">
            <li v-for="item in theoryApplications" :key="item.key">
              <button
                v-if="item.nodeId !== null"
                type="button"
                class="link-btn"
                @click="selectNode(item.nodeId)"
              >
                {{ item.title }}
              </button>
              <span v-else class="detail-item-title">{{ item.title }}</span>
              <span v-if="item.description" class="detail-item-desc">{{ item.description }}</span>
            </li>
          </ul>
          <p v-else class="panel-hint">论文未明确说明该理论在本文中的具体应用。</p>
        </section>
      </template>

      <!-- 数据处理 -->
      <template v-else-if="detail.kind === 'data' && detail.data">
        <section class="detail-block">
          <p class="panel-section-title">处理流程与操作（{{ dataPipeline.length }}）</p>
          <ul v-if="dataPipeline.length" class="detail-list">
            <li v-for="item in dataPipeline" :key="item.key">
              <button
                v-if="item.nodeId !== null"
                type="button"
                class="link-btn"
                @click="selectNode(item.nodeId)"
              >
                {{ item.title }}
              </button>
              <span v-else class="detail-item-title">{{ item.title }}</span>
              <span v-if="item.description" class="detail-item-desc">{{ item.description }}</span>
            </li>
          </ul>
          <p v-else class="panel-hint">论文未明确给出数据处理流程。</p>
        </section>
        <section class="detail-block">
          <p class="panel-section-title">参数</p>
          <ul v-if="dataParameters.length" class="detail-list">
            <li v-for="item in dataParameters" :key="item.key">
              <span class="detail-item-title">{{ item.title }}</span>
              <span v-if="item.description" class="detail-item-desc">{{ item.description }}</span>
            </li>
          </ul>
          <p v-else class="panel-hint">论文未明确给出处理参数。</p>
        </section>
        <section class="detail-block">
          <p class="panel-section-title">数据变化</p>
          <ul v-if="dataChanges.length" class="detail-list">
            <li v-for="item in dataChanges" :key="item.key">
              <span class="detail-item-title">{{ item.title }}</span>
              <span v-if="item.description" class="detail-item-desc">{{ item.description }}</span>
            </li>
          </ul>
          <p v-else class="panel-hint">论文未明确说明处理前后的数据变化。</p>
        </section>
      </template>

      <!-- 实验记录 -->
      <template v-else-if="detail.kind === 'experiment' && detail.experiment">
        <section class="detail-block">
          <p class="panel-section-title">实验记录</p>
          <dl class="kv-list">
            <div v-if="detail.experiment.experimentType">
              <dt>实验类型</dt>
              <dd>{{ detail.experiment.experimentType }}</dd>
            </div>
            <div v-if="detail.experiment.purpose">
              <dt>实验目的</dt>
              <dd>{{ detail.experiment.purpose }}</dd>
            </div>
            <div v-if="detail.experiment.setup">
              <dt>实验设置</dt>
              <dd>{{ detail.experiment.setup }}</dd>
            </div>
          </dl>
          <p
            v-if="!detail.experiment.experimentType && !detail.experiment.purpose && !detail.experiment.setup"
            class="panel-hint"
          >
            论文未明确说明该实验的类型、目的或设置。
          </p>
        </section>

        <section class="detail-block">
          <p class="panel-section-title">关键结果数值（{{ detail.experiment.results.length }}）</p>
          <div v-if="detail.experiment.results.length" class="result-list">
            <div
              v-for="(row, index) in detail.experiment.results"
              :key="`${row.method}-${row.metricLabel}-${index}`"
              class="result-card"
            >
              <div class="result-main">
                <button
                  v-if="row.metricNodeId !== null"
                  type="button"
                  class="link-chip"
                  @click="selectNode(row.metricNodeId)"
                >
                  {{ row.metricLabel }}
                </button>
                <span v-else-if="row.metricLabel" class="detail-chip">{{ row.metricLabel }}</span>
                <strong class="result-value">{{ row.value || '未给出数值' }}</strong>
              </div>
              <p class="result-meta">
                <span>方法：{{ row.method || '未说明' }}</span>
                <template v-if="row.datasetLabel">
                  <span> · 数据集：</span>
                  <button
                    v-if="row.datasetNodeId !== null"
                    type="button"
                    class="inline-link"
                    @click="selectNode(row.datasetNodeId)"
                  >
                    {{ row.datasetLabel }}
                  </button>
                  <span v-else>{{ row.datasetLabel }}</span>
                </template>
              </p>
              <p v-if="row.baseline" class="result-meta">对照：{{ row.baseline }}</p>
              <p v-if="row.comparison" class="result-meta">对比说明：{{ row.comparison }}</p>
              <p v-if="row.evidencePage" class="result-meta">证据页码：第 {{ row.evidencePage }} 页</p>
            </div>
          </div>
          <p v-else class="panel-hint">论文未在实验记录中给出明确结果数值。</p>
        </section>

        <section class="detail-block">
          <p class="panel-section-title">关联数据、指标与方法</p>
          <div v-if="detail.experiment.datasets.length" class="ref-row">
            <span class="ref-label">数据集</span>
            <div class="ref-list">
              <button
                v-for="item in detail.experiment.datasets"
                :key="item.nodeId ?? item.title"
                type="button"
                class="link-chip"
                @click="selectNode(item.nodeId)"
              >
                {{ item.title }}
              </button>
            </div>
          </div>
          <div v-if="detail.experiment.metrics.length" class="ref-row">
            <span class="ref-label">指标</span>
            <div class="ref-list">
              <button
                v-for="item in detail.experiment.metrics"
                :key="item.nodeId ?? item.title"
                type="button"
                class="link-chip"
                @click="selectNode(item.nodeId)"
              >
                {{ item.title }}
              </button>
            </div>
          </div>
          <div v-if="detail.experiment.methods.length" class="ref-row">
            <span class="ref-label">方法 / 模型</span>
            <div class="ref-list">
              <button
                v-for="item in detail.experiment.methods"
                :key="item.nodeId ?? item.title"
                type="button"
                class="link-chip"
                @click="selectNode(item.nodeId)"
              >
                {{ item.title }}
              </button>
            </div>
          </div>
          <p
            v-if="
              !detail.experiment.datasets.length &&
              !detail.experiment.metrics.length &&
              !detail.experiment.methods.length
            "
            class="panel-hint"
          >
            该实验尚未关联明确的数据集、指标或方法节点。
          </p>
        </section>

        <section class="detail-block">
          <p class="panel-section-title">实验发现（对结果的解释）</p>
          <p v-if="detail.experiment.findingsText" class="detail-paragraph">
            {{ detail.experiment.findingsText }}
          </p>
          <ul v-if="detail.experiment.findingNodes.length" class="ref-list is-column">
            <li v-for="item in detail.experiment.findingNodes" :key="item.nodeId ?? item.title">
              <button
                type="button"
                class="link-btn"
                @click="selectNode(item.nodeId)"
              >
                {{ item.title }}
              </button>
            </li>
          </ul>
          <p
            v-if="!detail.experiment.findingsText && !detail.experiment.findingNodes.length"
            class="panel-hint"
          >
            当前实验尚无独立实验发现节点。
          </p>
        </section>

        <section class="detail-block">
          <p class="panel-section-title">研究结论（作者观点）</p>
          <ul v-if="detail.experiment.linkedConclusions.length" class="ref-list is-column">
            <li
              v-for="item in detail.experiment.linkedConclusions"
              :key="item.nodeId ?? item.title"
            >
              <button
                v-if="item.nodeId !== null"
                type="button"
                class="link-btn"
                @click="selectNode(item.nodeId)"
              >
                {{ item.title }}
              </button>
              <span v-else class="detail-item-title">{{ item.title }}</span>
              <span v-if="item.note" class="detail-item-desc">{{ item.note }}</span>
            </li>
          </ul>
          <p v-if="detail.experiment.linkedConclusions.length" class="panel-hint">
            上述研究结论通过语义关联与本实验或其发现相连。
          </p>
          <template v-if="detail.experiment.boardConclusions.length">
            <p class="sub-section-note">同板块中的研究结论（当前未与本实验直接建立语义关联）</p>
            <ul class="ref-list is-column">
              <li
                v-for="item in detail.experiment.boardConclusions"
                :key="item.nodeId ?? item.title"
              >
                <button
                  type="button"
                  class="link-btn"
                  @click="selectNode(item.nodeId)"
                >
                  {{ item.title }}
                </button>
              </li>
            </ul>
          </template>
          <p
            v-if="
              !detail.experiment.linkedConclusions.length &&
              !detail.experiment.boardConclusions.length
            "
            class="panel-hint"
          >
            当前图谱尚未包含明确的研究结论节点。
          </p>
        </section>
      </template>

      <!-- 实验发现 / 研究结论：明确层次与关联实验 -->
      <template v-else-if="detail.kind === 'finding' || detail.kind === 'conclusion'">
        <section v-if="detail.experimentContext" class="detail-block">
          <p class="panel-section-title">所属实验记录</p>
          <button
            type="button"
            class="link-btn"
            @click="selectNode(detail.experimentContext.experimentId)"
          >
            {{ detail.experimentContext.experimentTitle }}
          </button>
        </section>
      </template>

      <!-- 通用属性（方法、创新、局限等） -->
      <template v-else>
        <section v-if="detail.attributes.length" class="detail-block">
          <p class="panel-section-title">属性信息</p>
          <dl class="kv-list">
            <div v-for="item in detail.attributes" :key="item.label">
              <dt>{{ item.label }}</dt>
              <dd>{{ item.value }}</dd>
            </div>
          </dl>
        </section>
      </template>

      <!-- 类型化详情的补充属性 -->
      <section
        v-if="detail.kind !== 'generic' && detail.attributes.length && detail.kind !== 'finding' && detail.kind !== 'conclusion'"
        class="detail-block"
      >
        <p class="panel-section-title">其他属性</p>
        <dl class="kv-list">
          <div v-for="item in detail.attributes" :key="item.label">
            <dt>{{ item.label }}</dt>
            <dd>{{ item.value }}</dd>
          </div>
        </dl>
      </section>

      <section v-if="node.content" class="detail-block">
        <p class="panel-section-title">详细说明</p>
        <p class="detail-paragraph">{{ node.content }}</p>
      </section>

      <section v-if="relations.length" class="detail-block">
        <p class="panel-section-title">重要语义关联（{{ relations.length }}）</p>
        <ul class="relation-list">
          <li v-for="relation in relations" :key="relation.id">
            <div class="relation-head">
              <span class="relation-type">{{ relation.label }}</span>
              <span class="relation-dir">
                {{ relation.direction === 'both' ? '双向比较' : relation.direction === 'out' ? '指向' : '来自' }}
              </span>
              <span v-if="relation.evidenceNature" class="relation-nature">
                {{ evidenceNatureLabel(relation.evidenceNature) }}
              </span>
            </div>
            <button
              type="button"
              class="relation-target"
              @click="selectNode(relation.otherId)"
            >
              {{ relation.otherTitle }}
            </button>
            <p v-if="relation.description" class="relation-desc">{{ relation.description }}</p>
          </li>
        </ul>
      </section>

      <section class="detail-block">
        <p class="panel-section-title">原文证据（{{ evidences.length }}）</p>
        <ul v-if="evidences.length" class="evidence-list">
          <li v-for="evidence in evidences" :key="evidence.id" class="evidence-item">
            <div class="evidence-head">
              <span
                class="evidence-nature"
                :class="{ 'is-inferred': evidence.evidenceNature === 'INFERRED' }"
              >
                {{ evidenceNatureLabel(evidence.evidenceNature) }}
              </span>
              <span v-if="evidenceLocation(evidence)" class="evidence-location">
                {{ evidenceLocation(evidence) }}
              </span>
            </div>
            <p v-if="evidence.evidenceText" class="evidence-text">{{ evidence.evidenceText }}</p>
            <p v-if="evidence.reasoning" class="evidence-reasoning">
              推理依据：{{ evidence.reasoning }}
            </p>
            <div v-if="evidence.evidenceLevel" class="evidence-level">
              证据程度：{{ evidenceLevelLabel(evidence.evidenceLevel) }}
            </div>
            <div v-if="evidence.needsConfirmation && editable" class="evidence-pending">
              <span class="mini-badge is-pending">待确认</span>
              <span>证据位置或原文待确认，仅定位页码，不自动高亮。</span>
            </div>
            <div class="evidence-actions">
              <button
                v-if="canLocatePaperGraphEvidence(evidence)"
                type="button"
                class="evidence-locate"
                @click="emit('locate-evidence', evidence)"
              >
                {{ paperGraphEvidenceLocateLabel(evidence) }} →
              </button>
              <span v-else class="evidence-no-locate">未记录页码，无法定位</span>
              <template v-if="editable">
                <button type="button" class="evidence-edit" @click="startEvidenceEdit(evidence)">
                  编辑
                </button>
                <button
                  type="button"
                  class="evidence-delete"
                  @click="emit('delete-evidence', evidence.id)"
                >
                  删除
                </button>
              </template>
            </div>
          </li>
        </ul>
        <p v-else class="panel-hint">该节点暂无绑定证据。</p>
      </section>

      <div v-if="detail.childGroups.length" class="panel-section">
        <template v-for="group in detail.childGroups" :key="group.key">
          <p class="panel-section-title">{{ group.label }}（{{ group.items.length }}）</p>
          <ul class="child-list">
            <li v-for="child in group.items" :key="child.id">
              <button type="button" class="child-link" @click="selectNode(child.id)">
                <span class="child-dot" :class="boardToneClass"></span>
                <span class="child-title">{{ child.title }}</span>
                <span v-if="child.needsConfirmation && editable" class="mini-badge is-pending">待确认</span>
                <span v-else-if="child.claimNature === 'AI_ANALYSIS'" class="mini-badge is-ai">AI</span>
              </button>
            </li>
          </ul>
        </template>
      </div>

      <div v-if="hasChildren" class="panel-section">
        <p class="panel-section-title">分支操作</p>
        <button type="button" class="panel-action" @click="emit('toggle-branch', node.id)">
          {{ branchActionLabel }}
        </button>
      </div>

      <PaperGraphFormDialog
        v-model:visible="editing"
        title="编辑节点"
        width="min(820px, 92vw)"
        :saving="saving"
        @submit="saveNodeEdit"
      >
        <el-form label-position="top" @submit.prevent="saveNodeEdit">
          <el-form-item label="节点标题" required>
            <el-input v-model="editTitle" maxlength="255" show-word-limit placeholder="请输入节点标题" />
          </el-form-item>
          <el-form-item label="摘要">
            <el-input
              v-model="editSummary"
              type="textarea"
              :rows="3"
              maxlength="1000"
              show-word-limit
              placeholder="简要说明该节点内容"
            />
          </el-form-item>
          <el-form-item label="内容">
            <el-input
              v-model="editContent"
              type="textarea"
              :rows="10"
              maxlength="8000"
              show-word-limit
              placeholder="节点详细内容"
            />
          </el-form-item>
          <el-form-item label="知识类型">
            <el-select v-model="editKnowledgeType" style="width: 100%">
              <el-option
                v-for="type in knowledgeTypeOptions"
                :key="type"
                :label="paperGraphKnowledgeTypeLabel(type)"
                :value="type"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="陈述性质">
            <el-select v-model="editClaimNature" style="width: 100%">
              <el-option label="作者明确陈述" value="AUTHOR_EXPLICIT" />
              <el-option label="AI 分析" value="AI_ANALYSIS" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="methodNatureRequired" label="方法性质" required>
            <el-select v-model="editMethodNature" style="width: 100%" placeholder="请选择方法性质">
              <el-option
                v-for="(label, value) in PAPER_GRAPH_METHOD_NATURE_LABELS"
                :key="value"
                :label="label"
                :value="value"
              />
            </el-select>
          </el-form-item>
        </el-form>
      </PaperGraphFormDialog>

      <PaperGraphFormDialog
        v-model:visible="evidenceDialogVisible"
        title="编辑证据"
        width="min(720px, 92vw)"
        :saving="saving"
        @submit="saveEvidenceEdit"
      >
        <el-form label-position="top" @submit.prevent="saveEvidenceEdit">
          <el-form-item label="证据性质">
            <el-select v-model="evidenceForm.evidenceNature" style="width: 100%">
              <el-option label="直接证据" value="DIRECT" />
              <el-option label="推理证据" value="INFERRED" />
            </el-select>
          </el-form-item>
          <el-form-item label="来源类型">
            <el-select v-model="evidenceForm.sourceKind" style="width: 100%">
              <el-option label="原文段落" value="PARAGRAPH" />
              <el-option label="图片 / 结构图" value="FIGURE" />
              <el-option label="表格" value="TABLE" />
              <el-option label="公式" value="FORMULA" />
            </el-select>
          </el-form-item>
          <el-form-item label="页码">
            <el-input v-model="evidenceForm.pageNumber" type="number" min="1" placeholder="例如：3" />
          </el-form-item>
          <el-form-item label="章节">
            <el-input v-model="evidenceForm.section" maxlength="255" show-word-limit placeholder="例如：Introduction" />
          </el-form-item>
          <el-form-item label="原文片段">
            <el-input
              v-model="evidenceForm.evidenceText"
              type="textarea"
              :rows="5"
              maxlength="4000"
              show-word-limit
              placeholder="论文原文片段"
            />
          </el-form-item>
          <el-form-item label="推理依据（推理证据必填）">
            <el-input
              v-model="evidenceForm.reasoning"
              type="textarea"
              :rows="3"
              maxlength="4000"
              show-word-limit
              placeholder="说明推理依据"
            />
          </el-form-item>
          <el-form-item label="证据程度">
            <el-select v-model="evidenceForm.evidenceLevel" style="width: 100%">
              <el-option label="不设置" value="" />
              <el-option label="有证据支持" value="SUPPORTED" />
              <el-option label="待进一步验证" value="TO_VERIFY" />
            </el-select>
          </el-form-item>
        </el-form>
      </PaperGraphFormDialog>
  </div>
</template>

<style scoped>
.node-panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
}

.panel-title-row {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-2);
}

.panel-title-main {
  display: flex;
  flex: 1;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.panel-title {
  margin: 0;
  font-family: var(--font-family-display);
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-snug);
  color: var(--color-text-primary);
  word-break: break-word;
}

.panel-tag {
  flex: none;
  padding: 1px 8px;
  font-size: var(--font-size-2xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.panel-tag[class*='tone-'] {
  color: var(--board-tone);
}

.panel-badges {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1);
}

.panel-chip {
  padding: 1px 8px;
  font-size: var(--font-size-2xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.panel-chip.is-ai {
  color: var(--color-info);
  background-color: var(--color-primary-light-9);
  border-color: var(--color-border-strong);
}

.panel-chip.is-layer.is-record {
  color: var(--color-warning);
  border-color: var(--color-warning);
}

.panel-chip.is-layer.is-finding {
  color: var(--color-info);
  border-color: var(--color-border-strong);
}

.panel-chip.is-layer.is-conclusion {
  color: var(--color-success);
  border-color: var(--color-success);
}

.mini-badge {
  display: inline-flex;
  flex: none;
  align-items: center;
  padding: 0 5px;
  font-size: var(--font-size-2xs);
  line-height: 16px;
  white-space: nowrap;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.mini-badge.is-pending {
  color: var(--color-warning);
  background-color: var(--color-bg-surface);
  border-color: var(--color-warning);
}

.mini-badge.is-ai {
  color: var(--color-info);
  background-color: var(--color-primary-light-9);
  border-color: var(--color-border-strong);
}

.mini-badge.is-related {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-7);
}

.graph-actions {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-2);
}

.confirm-btn {
  flex: none;
  padding: 5px 12px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-warning);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-warning);
  border-radius: var(--radius-md);
  transition:
    color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.confirm-btn:hover:not(:disabled) {
  background-color: var(--color-bg-subtle);
}

.confirm-btn:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.experiment-layer {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: var(--space-2) var(--space-3);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-left: 3px solid var(--color-border-strong);
  border-radius: var(--radius-md);
}

.experiment-layer.is-record {
  border-left-color: var(--color-warning);
}

.experiment-layer.is-finding {
  border-left-color: var(--color-info);
}

.experiment-layer.is-conclusion {
  border-left-color: var(--color-success);
}

.experiment-layer-label {
  font-size: var(--font-size-2xs);
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.06em;
  color: var(--color-text-tertiary);
}

.panel-summary {
  margin: 0;
  padding: var(--space-3);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.panel-section,
.detail-block {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.panel-section-title {
  margin: 0;
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.04em;
  color: var(--color-text-tertiary);
}

.panel-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.panel-action {
  align-self: flex-start;
  padding: 5px 12px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border-strong);
  border-radius: var(--radius-md);
  transition:
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.panel-action:hover {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.child-list,
.relation-list,
.evidence-list,
.detail-list,
.verify-list,
.result-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.child-link {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  padding: var(--space-2);
  font-family: inherit;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  text-align: left;
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.child-link:hover {
  background-color: var(--color-bg-hover);
  border-color: var(--color-primary-light-5);
}

.child-dot {
  flex: none;
  width: 7px;
  height: 7px;
  background-color: var(--board-tone, var(--color-primary-light-3));
  border-radius: 50%;
}

.child-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.relation-list li,
.verify-card,
.result-card {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.relation-head,
.verify-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1);
}

.relation-type {
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  color: var(--color-primary);
}

.relation-dir,
.relation-nature {
  padding: 0 6px;
  font-size: var(--font-size-2xs);
  line-height: 16px;
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.relation-target,
.verify-title,
.link-btn {
  align-self: flex-start;
  max-width: 100%;
  padding: 0;
  font-family: inherit;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  text-align: left;
  cursor: pointer;
  background: none;
  border: none;
}

.relation-target {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.relation-target:hover,
.verify-title:hover,
.link-btn:hover {
  color: var(--color-primary);
}

.verify-title {
  font-weight: var(--font-weight-medium);
}

.relation-desc,
.verify-desc,
.verify-meta,
.verify-result,
.detail-paragraph {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  word-break: break-word;
}

.verify-tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

.verify-meta {
  color: var(--color-text-tertiary);
}

.verify-results {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin: 0;
  padding-left: var(--space-3);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.detail-block {
  padding-top: var(--space-2);
  border-top: 1px solid var(--color-border);
}

.kv-list {
  display: flex;
  flex-direction: column;
  gap: 0;
  margin: 0;
  padding: 2px var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.kv-list div {
  display: grid;
  grid-template-columns: 72px minmax(0, 1fr);
  gap: var(--space-2);
  align-items: start;
  padding: 6px 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
}

.kv-list div + div {
  border-top: 1px solid var(--color-border);
}

.kv-list dt {
  min-width: 0;
  color: var(--color-text-tertiary);
  word-break: break-word;
}

.kv-list dd {
  min-width: 0;
  margin: 0;
  color: var(--color-text-primary);
  overflow-wrap: anywhere;
  word-break: break-word;
}

.view-switch {
  display: inline-flex;
  align-self: flex-start;
  align-items: center;
  gap: 2px;
  padding: 2px;
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.view-switch-btn {
  padding: 4px var(--space-3);
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
}

.view-switch-btn.is-active {
  color: var(--color-text-primary);
  background-color: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
}

.detail-list li {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding-left: var(--space-2);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  border-left: 2px solid var(--color-border);
}

.detail-item-title {
  color: var(--color-text-primary);
  word-break: break-word;
}

.detail-item-desc {
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  word-break: break-word;
}

.workflow-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.workflow-list li {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.workflow-head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.workflow-order {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 18px;
  height: 18px;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-2xs);
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-radius: 50%;
}

.workflow-title {
  font-weight: var(--font-weight-medium);
  word-break: break-word;
}

.workflow-module {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 2px;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.ref-row {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
}

.ref-label {
  flex: none;
  width: 64px;
  padding-top: 2px;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.ref-list {
  display: flex;
  flex: 1;
  flex-wrap: wrap;
  gap: var(--space-1);
  min-width: 0;
}

.ref-list.is-column {
  flex-direction: column;
  flex-wrap: nowrap;
}

.link-chip,
.detail-chip {
  display: inline-flex;
  align-items: center;
  padding: 2px var(--space-2);
  font-family: inherit;
  font-size: var(--font-size-xs);
  line-height: 18px;
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.link-chip {
  color: var(--color-primary);
  cursor: pointer;
  border-color: var(--color-primary-light-7);
}

.link-chip:hover {
  background-color: var(--color-primary-soft);
}

.code-block {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.code-label {
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.code-block pre {
  margin: 0;
  overflow-x: auto;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
  white-space: pre-wrap;
  word-break: break-word;
}

.result-card {
  gap: var(--space-1);
}

.result-main {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  min-width: 0;
}

.result-value {
  flex: none;
  font-family: var(--font-family-display);
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.result-meta {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  word-break: break-word;
}

.inline-link {
  padding: 0;
  font-family: inherit;
  font-size: inherit;
  color: var(--color-primary);
  cursor: pointer;
  background: none;
  border: none;
}

.inline-link:hover {
  text-decoration: underline;
}

.sub-section-note {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-2xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.evidence-item {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.evidence-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1);
}

.evidence-nature {
  padding: 0 6px;
  font-size: var(--font-size-2xs);
  line-height: 16px;
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border: 1px solid var(--color-primary-light-7);
  border-radius: var(--radius-pill);
}

.evidence-nature.is-inferred {
  color: var(--color-info);
  background-color: var(--color-bg-subtle);
  border-color: var(--color-border-strong);
}

.evidence-location {
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.evidence-text {
  margin: 0;
  padding-left: var(--space-2);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  border-left: 2px solid var(--color-border-strong);
  word-break: break-word;
}

.evidence-text.is-compact {
  font-size: var(--font-size-2xs);
}

.evidence-reasoning {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.evidence-level {
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.evidence-pending {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  font-size: var(--font-size-2xs);
  line-height: var(--line-height-base);
  color: var(--color-warning);
}

.evidence-actions {
  display: flex;
  align-items: center;
  justify-content: flex-start;
  padding-top: 2px;
}

.evidence-locate {
  padding: 2px 8px;
  font-family: inherit;
  font-size: var(--font-size-2xs);
  line-height: 18px;
  color: var(--color-primary);
  cursor: pointer;
  background-color: var(--color-primary-soft);
  border: 1px solid var(--color-primary-light-7);
  border-radius: var(--radius-pill);
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.evidence-locate:hover {
  background-color: var(--color-primary-light-9);
  border-color: var(--color-primary-light-5);
}

.evidence-no-locate {
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.evidence-actions {
  gap: var(--space-2);
}

.evidence-edit,
.evidence-delete {
  padding: 2px 8px;
  font-family: inherit;
  font-size: var(--font-size-2xs);
  line-height: 18px;
  cursor: pointer;
  background-color: transparent;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.evidence-edit {
  color: var(--color-primary);
}

.evidence-delete {
  color: var(--color-danger);
  border-color: var(--color-danger-light-5, var(--color-border));
}

.edit-actions-bar {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.view-btn {
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
  gap: 4px;
  padding: 1px 8px;
  font-family: inherit;
  font-size: var(--font-size-2xs);
  font-weight: var(--font-weight-semibold, 600);
  line-height: 1.6;
  color: var(--color-primary);
  cursor: pointer;
  background-color: var(--color-primary-soft, #eef6f1);
  border: 1px solid var(--color-primary-light-5, #b9d8c6);
  border-radius: var(--radius-pill);
  transition:
    color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.view-btn:hover {
  color: #fff;
  background-color: var(--color-primary);
  border-color: var(--color-primary);
}

.view-btn-icon {
  width: 12px;
  height: 12px;
}

.tone-background {
  --board-tone: var(--graph-board-background);
  --board-soft: var(--graph-board-background-soft);
  --board-border: var(--graph-board-background-border);
}

.tone-method {
  --board-tone: var(--graph-board-method);
  --board-soft: var(--graph-board-method-soft);
  --board-border: var(--graph-board-method-border);
}

.tone-experiment {
  --board-tone: var(--graph-board-experiment);
  --board-soft: var(--graph-board-experiment-soft);
  --board-border: var(--graph-board-experiment-border);
}

.tone-limitation {
  --board-tone: var(--graph-board-limitation);
  --board-soft: var(--graph-board-limitation-soft);
  --board-border: var(--graph-board-limitation-border);
}
</style>
