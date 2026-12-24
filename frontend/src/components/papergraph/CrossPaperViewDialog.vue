<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchCrossPaperRelated } from '@/api/crossPaper'
import { isApiError } from '@/request/error'
import type { CrossPaperRelatedPapers } from '@/types/crossPaper'
import { paperGraphKnowledgeTypeLabel } from '@/utils/paperGraph'

interface Props {
  visible: boolean
  projectId: number
  paperId: number
  nodeId: number
  nodeTitle: string
  knowledgeType: string
  currentPaperTitle?: string
}

const props = withDefaults(defineProps<Props>(), {
  currentPaperTitle: '',
})

const emit = defineEmits<{
  'update:visible': [value: boolean]
  single: []
  confirm: [paperIds: number[]]
}>()

const POLL_INTERVAL_MS = 1500
const MAX_POLL_ATTEMPTS = 40

const loading = ref(false)
const errorMessage = ref('')
const result = ref<CrossPaperRelatedPapers | null>(null)
const selectedOtherIds = ref<number[]>([])
const pollAttempts = ref(0)
let pollTimer: number | null = null

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const typeLabel = computed(() =>
  props.knowledgeType ? paperGraphKnowledgeTypeLabel(props.knowledgeType) : '',
)

const relatedPapers = computed(() => result.value?.relatedPapers ?? [])
const isMatching = computed(() => result.value?.status === 'MATCHING')
const matchingTimedOut = computed(
  () => isMatching.value && pollAttempts.value >= MAX_POLL_ATTEMPTS,
)
const hasRelated = computed(() => relatedPapers.value.length > 0)
const showMultiSection = computed(
  () => loading.value || Boolean(errorMessage.value) || isMatching.value || hasRelated.value,
)
const canConfirm = computed(() => hasRelated.value && selectedOtherIds.value.length > 0)
const confirmHint = computed(() => {
  if (!hasRelated.value) {
    return ''
  }
  if (selectedOtherIds.value.length === 0) {
    return '请至少勾选一篇其他论文一起阅读'
  }
  return `将一起阅读 ${selectedOtherIds.value.length + 1} 篇论文`
})

function stopPolling(): void {
  if (pollTimer !== null) {
    window.clearInterval(pollTimer)
    pollTimer = null
  }
}

function resolveError(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function togglePaper(paperId: number, checked: boolean): void {
  if (checked) {
    if (!selectedOtherIds.value.includes(paperId)) {
      selectedOtherIds.value = [...selectedOtherIds.value, paperId]
    }
  } else {
    selectedOtherIds.value = selectedOtherIds.value.filter((id) => id !== paperId)
  }
}

function schedulePolling(): void {
  stopPolling()
  pollTimer = window.setInterval(() => {
    pollAttempts.value += 1
    if (pollAttempts.value > MAX_POLL_ATTEMPTS) {
      stopPolling()
      return
    }
    void load(false)
  }, POLL_INTERVAL_MS)
}

async function load(showLoading: boolean): Promise<void> {
  if (!props.projectId || !props.paperId || !props.nodeId) {
    return
  }
  if (showLoading) {
    loading.value = true
    errorMessage.value = ''
    result.value = null
  }
  try {
    const data = await fetchCrossPaperRelated(props.projectId, props.paperId, props.nodeId)
    result.value = data
    errorMessage.value = ''
    if (data.status === 'MATCHING') {
      if (pollAttempts.value === 0) {
        pollAttempts.value = 0
      }
      if (!matchingTimedOut.value) {
        schedulePolling()
      } else {
        stopPolling()
      }
    } else {
      stopPolling()
      const validIds = new Set(data.relatedPapers.map((item) => item.paperId))
      selectedOtherIds.value = selectedOtherIds.value.filter((id) => validIds.has(id))
    }
  } catch (error) {
    stopPolling()
    if (showLoading) {
      errorMessage.value = resolveError(error, '关联论文加载失败，请稍后重试')
    }
  } finally {
    if (showLoading) {
      loading.value = false
    }
  }
}

function reload(): void {
  stopPolling()
  pollAttempts.value = 0
  selectedOtherIds.value = []
  void load(true)
}

function handleSingleView(): void {
  dialogVisible.value = false
  emit('single')
}

function handleConfirm(): void {
  if (!canConfirm.value) {
    ElMessage.warning('请至少勾选一篇其他论文一起阅读')
    return
  }
  stopPolling()
  dialogVisible.value = false
  emit('confirm', [props.paperId, ...selectedOtherIds.value])
}

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      reload()
    } else {
      stopPolling()
    }
  },
)

watch(
  () => [props.projectId, props.paperId, props.nodeId],
  () => {
    if (props.visible) {
      reload()
    }
  },
)

onBeforeUnmount(stopPolling)
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    title="查看知识节点"
    width="min(560px, 92vw)"
    append-to-body
    :close-on-click-modal="false"
    class="cross-paper-dialog"
  >
    <div class="cross-dialog">
      <div class="node-summary">
        <p class="node-name">{{ nodeTitle }}</p>
        <span v-if="typeLabel" class="node-type">{{ typeLabel }}</span>
      </div>

      <section class="view-section">
        <div class="section-head">
          <div>
            <p class="section-title">单篇论文查看</p>
            <p class="section-desc">沿用当前节点详情与原文证据定位。</p>
          </div>
          <el-button size="small" @click="handleSingleView">单篇查看</el-button>
        </div>
      </section>

      <section v-if="showMultiSection" class="view-section">
        <div class="section-head">
          <div>
            <p class="section-title">多篇论文联合查看</p>
            <p class="section-desc">查看该项目其他论文中与当前知识相关的原文内容。</p>
          </div>
        </div>

        <div v-if="loading" class="section-state">
          <span class="state-dot"></span>
          正在查询关联论文…
        </div>

        <div v-else-if="errorMessage" class="section-state is-error">
          <span>{{ errorMessage }}</span>
          <el-button link type="primary" size="small" @click="reload">重试</el-button>
        </div>

        <div v-else-if="isMatching && !matchingTimedOut" class="section-state">
          <span class="state-dot"></span>
          正在自动识别其他论文中的相关知识，请稍候…
        </div>

        <div v-else-if="isMatching && matchingTimedOut" class="section-state">
          <span>正在匹配其他论文中的相关知识，耗时较长，可稍后重新打开查看。</span>
          <el-button link type="primary" size="small" @click="reload">重新查询</el-button>
        </div>

        <template v-else-if="hasRelated">
          <ul class="paper-list">
            <li class="paper-row is-current">
              <span class="check-box is-checked is-disabled" aria-label="当前论文已选中"></span>
              <div class="paper-main">
                <p class="paper-title">{{ currentPaperTitle || '当前论文' }}</p>
                <p class="paper-meta">
                  <span class="current-tag">当前论文</span>
                  <span class="match-label">{{ result?.matchTypeLabel || '当前节点' }}</span>
                </p>
              </div>
              <span class="relevance-chip" title="当前节点所在论文，默认一起阅读">已选</span>
            </li>
            <li v-for="paper in relatedPapers" :key="paper.paperId" class="paper-row">
              <label class="paper-check">
                <input
                  type="checkbox"
                  :checked="selectedOtherIds.includes(paper.paperId)"
                  @change="togglePaper(paper.paperId, ($event.target as HTMLInputElement).checked)"
                />
                <span class="check-box" :class="{ 'is-checked': selectedOtherIds.includes(paper.paperId) }"></span>
              </label>
              <div class="paper-main">
                <p class="paper-title" :title="paper.title">{{ paper.title }}</p>
                <p class="paper-meta">
                  <span class="match-label">{{ paper.relevanceLabel }}</span>
                  <span v-if="paper.evidenceCount > 0" class="evidence-count">
                    {{ paper.evidenceCount }} 处原文
                  </span>
                </p>
              </div>
              <span
                class="relevance-chip"
                :title="`展示相关度：${paper.relevanceLabel}，按匹配关系与原文证据密度计算`"
              >
                相关度 {{ paper.relevanceScore }}
              </span>
            </li>
          </ul>
          <p class="section-footnote">
            相关度按匹配关系与原文证据密度计算，便于判断阅读优先级；匹配可信度单独记录。由你决定一起阅读的论文，系统不会自动替选。
          </p>
        </template>

      </section>
      <p v-else class="empty-related-note">
        暂未在其他论文中发现与当前节点相关联的知识内容，当前仅可单篇查看。
      </p>
    </div>

    <template #footer>
      <div class="dialog-footer">
        <span class="footer-hint">{{ confirmHint }}</span>
        <div class="footer-actions">
          <el-button @click="dialogVisible = false">取消</el-button>
          <el-button type="primary" :disabled="!canConfirm" @click="handleConfirm">
            进入联合阅读
          </el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.cross-dialog {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.node-summary {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
  background-color: var(--color-bg-subtle, #f7f8fa);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md, 8px);
}

.node-name {
  margin: 0;
  font-size: var(--font-size-md, 15px);
  font-weight: var(--font-weight-semibold, 600);
  color: var(--color-text-primary);
}

.node-type {
  padding: 2px 8px;
  font-size: 11px;
  color: var(--color-secondary);
  background-color: var(--color-primary-soft);
  border-radius: 999px;
}

.view-section {
  padding: var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md, 8px);
}

.section-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
}

.section-title {
  margin: 0 0 4px;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-semibold, 600);
  color: var(--color-text-primary);
}

.section-desc {
  margin: 0;
  font-size: 12px;
  color: var(--color-text-tertiary);
}

.section-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-2);
  margin-top: var(--space-3);
  padding: var(--space-4);
  font-size: 13px;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-page, #fafafa);
  border-radius: var(--radius-md, 8px);
}

.section-state.is-error {
  color: var(--color-danger);
}

.section-state.is-empty {
  color: var(--color-text-tertiary);
}

.state-dot {
  width: 7px;
  height: 7px;
  background-color: var(--color-primary);
  border-radius: 50%;
  animation: pulse-dot 1.2s ease-in-out infinite;
}

@keyframes pulse-dot {
  0%,
  100% {
    opacity: 0.35;
  }
  50% {
    opacity: 1;
  }
}

.paper-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: 0;
  margin: var(--space-3) 0 0;
  list-style: none;
}

.paper-row {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md, 8px);
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.paper-row:hover {
  border-color: var(--color-border-strong);
  background-color: var(--color-bg-hover);
}

.paper-row.is-current {
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.paper-check {
  display: inline-flex;
  align-items: center;
  cursor: pointer;
}

.paper-check input {
  position: absolute;
  opacity: 0;
  width: 1px;
  height: 1px;
}

.check-box {
  position: relative;
  display: inline-block;
  width: 16px;
  height: 16px;
  border: 1.5px solid var(--color-border-strong);
  border-radius: 4px;
  background-color: var(--color-bg-surface);
  transition: all 0.15s ease;
}

.check-box.is-checked {
  border-color: var(--color-primary);
  background-color: var(--color-primary);
}

.check-box.is-checked::after {
  content: '';
  position: absolute;
  left: 4.5px;
  top: 1.5px;
  width: 4px;
  height: 8px;
  border: solid #fff;
  border-width: 0 1.8px 1.8px 0;
  transform: rotate(45deg);
}

.check-box.is-disabled {
  opacity: 0.85;
}

.paper-main {
  flex: 1;
  min-width: 0;
}

.paper-title {
  margin: 0 0 4px;
  overflow: hidden;
  font-size: 13px;
  font-weight: 500;
  line-height: 1.4;
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.paper-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin: 0;
  font-size: 11px;
  color: var(--color-text-tertiary);
}

.current-tag {
  color: var(--color-secondary);
}

.match-label {
  color: var(--color-info);
}

.evidence-count {
  color: var(--color-text-tertiary);
}

.relevance-chip {
  flex-shrink: 0;
  padding: 2px 8px;
  font-size: 11px;
  color: var(--color-secondary);
  background-color: var(--color-primary-soft);
  border-radius: 999px;
  white-space: nowrap;
}

.section-footnote {
  margin: var(--space-3) 0 0;
  font-size: 11px;
  line-height: 1.6;
  color: var(--color-text-tertiary);
}

.empty-related-note {
  margin: 0;
  padding: var(--space-3) var(--space-4);
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-page, #fafafa);
  border: 1px dashed var(--color-border);
  border-radius: var(--radius-md, 8px);
}

.dialog-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  width: 100%;
}

.footer-hint {
  font-size: 12px;
  color: var(--color-text-tertiary);
  text-align: left;
}

.footer-actions {
  display: flex;
  gap: var(--space-2);
  flex-shrink: 0;
}
</style>
