<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import PaperGraphFormDialog from './PaperGraphFormDialog.vue'
import type {
  PaperGraphEvidenceItem,
  PaperGraphEvidencePayload,
  PaperGraphNodeItem,
  PaperGraphRelationItem,
  PaperGraphRelationUpdatePayload,
} from '@/types/paperGraph'
import {
  PAPER_GRAPH_EVIDENCE_LEVEL_LABELS,
  PAPER_GRAPH_EVIDENCE_NATURE_LABELS,
  PAPER_GRAPH_EVIDENCE_SOURCE_LABELS,
  PAPER_GRAPH_SEMANTIC_RELATIONS,
  getPaperGraphRelation,
  paperGraphKnowledgeTypeLabel,
} from '@/utils/paperGraph'
import {
  canLocatePaperGraphEvidence,
  paperGraphEvidenceLocateLabel,
} from '@/utils/paperGraphEvidence'

const props = defineProps<{
  relation: PaperGraphRelationItem
  sourceNode: PaperGraphNodeItem | null
  targetNode: PaperGraphNodeItem | null
  evidences: PaperGraphEvidenceItem[]
  reviewing?: boolean
  editable?: boolean
  saving?: boolean
  deleting?: boolean
}>()

const emit = defineEmits<{
  (event: 'select-node', nodeId: number): void
  (event: 'close'): void
  (event: 'locate-evidence', evidence: PaperGraphEvidenceItem): void
  (event: 'confirm-relation', relationId: number): void
  (event: 'update-relation', payload: PaperGraphRelationUpdatePayload): void
  (event: 'delete-relation', relationId: number): void
  (event: 'update-evidence', evidenceId: number, payload: PaperGraphEvidencePayload): void
  (event: 'delete-evidence', evidenceId: number): void
}>()

const editing = ref(false)
const editRelationType = ref('')
const editDescription = ref('')
const editEvidenceNature = ref('DIRECT')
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
const evidenceDialogVisible = computed({
  get: () => editingEvidenceId.value !== null,
  set: (value: boolean) => {
    if (!value) {
      editingEvidenceId.value = null
    }
  },
})

watch(
  () => props.relation,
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

function startRelationEdit(): void {
  editRelationType.value = props.relation.relationType ?? ''
  editDescription.value = props.relation.description ?? ''
  editEvidenceNature.value = props.relation.evidenceNature ?? 'DIRECT'
  editing.value = true
}

function saveRelationEdit(): void {
  const description = editDescription.value.trim()
  if (!description) {
    ElMessage.warning('请填写关系说明')
    return
  }
  emit('update-relation', {
    relationType: editRelationType.value,
    description,
    evidenceNature: editEvidenceNature.value,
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

const definition = computed(() => getPaperGraphRelation(props.relation.relationType))
const relationLabel = computed(
  () => props.relation.label || definition.value?.label || props.relation.relationType || '语义关联',
)
const relationDescription = computed(
  () => props.relation.description || definition.value?.description || '',
)
const directed = computed(() => definition.value?.directed !== false)

function nodeTitle(node: PaperGraphNodeItem | null, fallbackId: number): string {
  return node?.title ?? `节点 #${fallbackId}`
}

function nodeType(node: PaperGraphNodeItem | null): string {
  return node ? paperGraphKnowledgeTypeLabel(node.knowledgeType) : '未找到节点'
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
  <div class="relation-panel">
    <div class="relation-mode-bar">
      <button type="button" class="panel-back" @click="emit('close')">← 返回节点信息</button>
      <span class="relation-mode-label">语义关联</span>
    </div>

    <div class="relation-title-row">
      <h3 class="relation-title">{{ relationLabel }}</h3>
      <span class="mini-badge">{{ directed ? '有向关联' : '无向比较' }}</span>
    </div>
    <div class="panel-badges">
      <span class="panel-chip">受控语义关联</span>
      <span v-if="relation.evidenceNature" class="panel-chip is-evidence">
        {{ evidenceNatureLabel(relation.evidenceNature) }}证据
      </span>
      <span v-if="relation.needsConfirmation && editable" class="mini-badge is-pending">待确认</span>
    </div>
    <p v-if="relationDescription && !editing" class="relation-description">{{ relationDescription }}</p>
    <div v-if="editable" class="edit-actions-bar">
      <button type="button" class="panel-action" @click="startRelationEdit">编辑关联</button>
      <button
        type="button"
        class="panel-action"
        :disabled="deleting"
        @click="emit('delete-relation', relation.id)"
      >
        {{ deleting ? '删除中…' : '删除关联' }}
      </button>
      <button
        v-if="relation.needsConfirmation"
        type="button"
        class="confirm-btn"
        :disabled="reviewing"
        @click="emit('confirm-relation', relation.id)"
      >
        {{ reviewing ? '确认中…' : '确认无误' }}
      </button>
    </div>

    <section class="panel-section">
      <p class="panel-section-title">关联节点</p>
      <div class="endpoint-list">
        <div class="endpoint-item">
          <span class="endpoint-role">{{ directed ? '起点' : '节点 A' }}</span>
          <button
            v-if="sourceNode"
            type="button"
            class="endpoint-link"
            @click="emit('select-node', sourceNode.id)"
          >
            {{ nodeTitle(sourceNode, relation.sourceNodeId) }}
          </button>
          <span v-else class="endpoint-missing">{{ nodeTitle(null, relation.sourceNodeId) }}</span>
          <span class="endpoint-type">{{ nodeType(sourceNode) }}</span>
        </div>
        <span class="endpoint-arrow" aria-hidden="true">{{ directed ? '→' : '↔' }}</span>
        <div class="endpoint-item">
          <span class="endpoint-role">{{ directed ? '终点' : '节点 B' }}</span>
          <button
            v-if="targetNode"
            type="button"
            class="endpoint-link"
            @click="emit('select-node', targetNode.id)"
          >
            {{ nodeTitle(targetNode, relation.targetNodeId) }}
          </button>
          <span v-else class="endpoint-missing">{{ nodeTitle(null, relation.targetNodeId) }}</span>
          <span class="endpoint-type">{{ nodeType(targetNode) }}</span>
        </div>
      </div>
    </section>

    <section class="panel-section">
      <p class="panel-section-title">关联证据（{{ evidences.length }}）</p>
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
            <span>证据原文或位置仍需人工确认，仅定位页码，不自动高亮。</span>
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
      <p v-else class="panel-hint">该语义关联暂无绑定证据，请谨慎使用。</p>
    </section>

    <PaperGraphFormDialog
      v-model:visible="editing"
      title="编辑语义关联"
      width="min(720px, 92vw)"
      :saving="saving"
      @submit="saveRelationEdit"
    >
      <el-form label-position="top" @submit.prevent="saveRelationEdit">
        <el-form-item label="关联类型" required>
          <el-select v-model="editRelationType" style="width: 100%">
            <el-option
              v-for="item in PAPER_GRAPH_SEMANTIC_RELATIONS"
              :key="item.code"
              :label="item.label"
              :value="item.code"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="关系说明" required>
          <el-input
            v-model="editDescription"
            type="textarea"
            :rows="4"
            maxlength="1000"
            show-word-limit
            placeholder="说明两个知识节点之间的关系"
          />
        </el-form-item>
        <el-form-item label="证据性质">
          <el-select v-model="editEvidenceNature" style="width: 100%">
            <el-option label="直接证据" value="DIRECT" />
            <el-option label="推理证据" value="INFERRED" />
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
.relation-panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
}

.relation-mode-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  padding-bottom: var(--space-2);
  border-bottom: 1px solid var(--color-border);
}

.panel-back {
  padding: 0;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-primary);
  cursor: pointer;
  background: none;
  border: none;
}

.panel-back:hover {
  text-decoration: underline;
}

.relation-mode-label {
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.relation-title-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.relation-title {
  margin: 0;
  font-family: var(--font-family-display);
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-snug);
  color: var(--color-text-primary);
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

.panel-chip.is-evidence {
  color: var(--color-info);
  border-color: var(--color-border-strong);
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

.relation-description {
  margin: 0;
  padding: var(--space-3);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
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

.panel-section {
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

.endpoint-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.endpoint-item {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.endpoint-role {
  flex: none;
  width: 40px;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.endpoint-link {
  padding: 0;
  font-family: inherit;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
  text-align: left;
  cursor: pointer;
  background: none;
  border: none;
}

.endpoint-link:hover {
  color: var(--color-primary);
}

.endpoint-missing {
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.endpoint-type {
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.endpoint-arrow {
  align-self: flex-start;
  padding-left: 48px;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.evidence-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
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
  align-items: center;
  gap: var(--space-2);
  font-size: var(--font-size-2xs);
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

.panel-action:hover:not(:disabled) {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.panel-action:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

</style>
