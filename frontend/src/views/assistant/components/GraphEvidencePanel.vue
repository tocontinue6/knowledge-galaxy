<script setup lang="ts">
import { computed } from 'vue'
import type { EvidenceSummary, GraphRelationEvidence } from '@/types/assistant'

interface Props {
  evidence: EvidenceSummary | null
}

const props = defineProps<Props>()

const emit = defineEmits<{
  open: [relation: GraphRelationEvidence]
}>()

const total = computed(() => {
  const item = props.evidence
  if (!item) {
    return 0
  }
  return item.chunkCount + item.knowledgeCount + item.relationCount + item.relationEvidenceCount
})

function relationLabel(relation: GraphRelationEvidence): string {
  return relation.label || relation.type || '关系'
}

function confidenceText(value: number): string {
  return Number.isFinite(value) ? value.toFixed(3) : '-'
}
</script>

<template>
  <div class="graph-evidence" data-feature="agent.graph-evidence">
    <div v-if="!evidence || total === 0" class="panel-empty">
      本次回答未使用图谱证据。涉及方法、关系或跨论文对比的问题会自动检索图谱。
    </div>
    <template v-else>
      <div class="evidence-meter">
        <span class="meter-item">原文 {{ evidence.chunkCount }}</span>
        <span class="meter-item">知识 {{ evidence.knowledgeCount }}</span>
        <span class="meter-item">关系 {{ evidence.relationCount }}</span>
        <span class="meter-item">证据 {{ evidence.relationEvidenceCount }}</span>
      </div>

      <p v-if="evidence.insufficient" class="evidence-warning">
        证据不足：未检索到可引用的原文分块，回答只会给出线索。
      </p>
      <p v-if="evidence.budgetExhausted" class="evidence-warning">
        工具预算已用尽，后续检索被跳过。
      </p>
      <p v-else-if="evidence.truncated" class="evidence-tip">
        证据较多，已按优先级截断。
      </p>
      <p v-if="evidence.conflicts.length > 0" class="evidence-warning">
        检测到 {{ evidence.conflicts.length }} 组不同结论，回答中会分别标注来源。
      </p>

      <ul v-if="evidence.relations.length > 0" class="relation-list">
        <li v-for="relation in evidence.relations" :key="relation.relationId" class="relation-item">
          <div class="relation-head">
            <span class="relation-type">{{ relationLabel(relation) }}</span>
            <span class="relation-confidence">
              置信度 {{ confidenceText(relation.confidence) }}
            </span>
          </div>
          <p class="relation-endpoints">
            {{ relation.sourceTitle || `实体 #${relation.sourceId ?? '-'}` }}
            <span class="relation-arrow">→</span>
            {{ relation.targetTitle || `实体 #${relation.targetId ?? '-'}` }}
          </p>
          <div class="relation-foot">
            <span v-if="relation.judgmentType" class="relation-tag">{{ relation.judgmentType }}</span>
            <span v-if="relation.pageNumber" class="relation-page">第 {{ relation.pageNumber }} 页</span>
            <button
              type="button"
              class="relation-open"
              :disabled="!relation.sourceId"
              :title="relation.sourceId ? '在知识图谱中定位起点实体' : '该关系暂无可定位节点'"
              @click="emit('open', relation)"
            >
              查看图谱
            </button>
          </div>
        </li>
      </ul>
    </template>
  </div>
</template>

<style scoped>
.graph-evidence {
  display: flex;
  flex-direction: column;
  height: 100%;
  overflow-y: auto;
}

.panel-empty {
  padding: var(--space-4);
  font-size: var(--font-size-sm);
  line-height: 1.7;
  color: var(--color-text-tertiary);
}

.evidence-meter {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  padding: var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.meter-item {
  padding: 1px var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.evidence-warning,
.evidence-tip {
  margin: 0;
  padding: var(--space-2) var(--space-3);
  font-size: var(--font-size-xs);
  line-height: 1.6;
}

.evidence-warning {
  color: var(--color-warning, #b88230);
  border-bottom: 1px solid var(--color-border);
}

.evidence-tip {
  color: var(--color-text-tertiary);
}

.relation-list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.relation-item {
  padding: var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.relation-head {
  display: flex;
  align-items: baseline;
  gap: var(--space-2);
}

.relation-type {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.relation-confidence,
.relation-page,
.relation-tag {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.relation-endpoints {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  word-break: break-word;
}

.relation-arrow {
  margin: 0 var(--space-1);
  color: var(--color-text-tertiary);
}

.relation-foot {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-2);
}

.relation-open {
  margin-left: auto;
  padding: 0;
  font-size: var(--font-size-xs);
  color: var(--color-primary);
  cursor: pointer;
  background: none;
  border: none;
}

.relation-open:disabled {
  color: var(--color-text-tertiary);
  cursor: not-allowed;
}
</style>
