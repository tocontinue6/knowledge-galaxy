<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createPaperReference,
  deletePaperReference,
  fetchPaperReferences,
} from '@/api/literature-extra'
import {
  analyzePaperReferenceIntent,
  correctPaperReferenceIntent,
  extractPaperReferences,
  fetchReferenceIntentHistory,
} from '@/api/annotation'
import { isApiError } from '@/request/error'
import { formatDateTime } from '@/utils/format'
import {
  CITATION_INTENT_LABELS,
  CITATION_RELATION_LABELS,
  type CitationIntentHistoryItem,
  type PaperReferenceItem,
} from '@/types/literature-extra'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StateWrapper from '@/components/common/StateWrapper.vue'

interface Props {
  /** 文献 ID，由父组件（文献详情页）传入 */
  paperId: number
}

interface ReferenceFormModel {
  citedTitle: string
  citedDoi: string
  citedYear: number | undefined
  rawText: string
}

const props = defineProps<Props>()

const items = ref<PaperReferenceItem[]>([])
const loading = ref(false)
const errorMessage = ref('')
const formVisible = ref(false)
const submitting = ref(false)
const formErrorMessage = ref('')
const deletingId = ref<number | null>(null)
const extracting = ref(false)
const analyzing = ref(false)

// ---------------------------------------------------------------- 人工纠错

const correctVisible = ref(false)
const correctTarget = ref<PaperReferenceItem | null>(null)
const correctSaving = ref(false)
const correctForm = reactive({
  citationIntent: 'BACKGROUND',
  relationType: '',
  analysisText: '',
  evidencePage: undefined as number | undefined,
  evidenceText: '',
  confidence: undefined as number | undefined,
  note: '',
})

const historyVisible = ref(false)
const historyLoading = ref(false)
const historyTarget = ref<PaperReferenceItem | null>(null)
const historyItems = ref<CitationIntentHistoryItem[]>([])

const ANALYSIS_FIELD_LABELS: Record<string, string> = {
  citationIntent: '引用意图',
  relationType: '引用关系',
  analysisText: '分析说明',
  evidencePage: '证据页码',
  evidenceText: '证据原文',
  confidence: '置信度',
  analysisStatus: '分析状态',
}

function openCorrect(item: PaperReferenceItem): void {
  correctTarget.value = item
  correctForm.citationIntent = item.citationIntent || 'BACKGROUND'
  correctForm.relationType = item.relationType || ''
  correctForm.analysisText = item.analysisText || ''
  correctForm.evidencePage = item.evidencePage ?? undefined
  correctForm.evidenceText = item.evidenceText || ''
  correctForm.confidence = item.confidence ?? undefined
  correctForm.note = ''
  correctVisible.value = true
}

async function submitCorrect(): Promise<void> {
  if (!correctTarget.value || correctSaving.value) {
    return
  }
  correctSaving.value = true
  try {
    await correctPaperReferenceIntent(props.paperId, correctTarget.value.id, {
      citationIntent: correctForm.citationIntent,
      relationType: correctForm.relationType || null,
      analysisText: correctForm.analysisText.trim() || null,
      evidencePage: correctForm.evidencePage ?? null,
      evidenceText: correctForm.evidenceText.trim() || null,
      confidence: correctForm.confidence ?? null,
      note: correctForm.note.trim() || null,
    })
    ElMessage.success('引用意图已纠正，修改历史已记录')
    correctVisible.value = false
    await loadReferences()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '纠错失败，请稍后重试'))
  } finally {
    correctSaving.value = false
  }
}

async function openHistory(item: PaperReferenceItem): Promise<void> {
  historyTarget.value = item
  historyVisible.value = true
  historyLoading.value = true
  historyItems.value = []
  try {
    historyItems.value = await fetchReferenceIntentHistory(props.paperId, item.id)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '纠错历史加载失败'))
  } finally {
    historyLoading.value = false
  }
}

function snapshotEntries(
  snapshot: Record<string, unknown> | null,
): Array<{ label: string; value: string }> {
  if (!snapshot) {
    return []
  }
  return Object.entries(snapshot)
    .filter(([, value]) => value !== null && value !== undefined && value !== '')
    .map(([key, value]) => ({
      label: ANALYSIS_FIELD_LABELS[key] ?? key,
      value: String(value),
    }))
}

const form = reactive<ReferenceFormModel>({
  citedTitle: '',
  citedDoi: '',
  citedYear: undefined,
  rawText: '',
})

const isEmpty = computed(
  () => !loading.value && !errorMessage.value && items.value.length === 0,
)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function resetForm(): void {
  form.citedTitle = ''
  form.citedDoi = ''
  form.citedYear = undefined
  form.rawText = ''
  formErrorMessage.value = ''
}

async function loadReferences(): Promise<void> {
  if (!props.paperId) {
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    items.value = await fetchPaperReferences(props.paperId)
  } catch (error) {
    items.value = []
    errorMessage.value = resolveErrorMessage(error, '引用关系加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function toggleForm(): void {
  formVisible.value = !formVisible.value
  if (!formVisible.value) {
    resetForm()
  }
}

async function handleSubmit(): Promise<void> {
  if (submitting.value) {
    return
  }
  const title = form.citedTitle.trim()
  const doi = form.citedDoi.trim()
  const rawText = form.rawText.trim()
  if (!title && !doi && !rawText) {
    formErrorMessage.value = '被引文献标题、DOI 与原始引用文本至少填写一项'
    return
  }
  submitting.value = true
  formErrorMessage.value = ''
  try {
    await createPaperReference(props.paperId, {
      citedTitle: title || null,
      citedDoi: doi || null,
      citedYear: form.citedYear ?? null,
      rawText: rawText || null,
    })
    ElMessage.success('引用关系已新增')
    resetForm()
    formVisible.value = false
    await loadReferences()
  } catch (error) {
    formErrorMessage.value = resolveErrorMessage(error, '新增失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}

/** 从正文自动抽取：后端按参考文献页与末页识别条目，已存在的按 DOI / 标题去重 */
async function handleExtract(): Promise<void> {
  if (extracting.value) {
    return
  }
  extracting.value = true
  try {
    const result = await extractPaperReferences(props.paperId)
    if (result.createdCount > 0) {
      ElMessage.success(`已抽取 ${result.createdCount} 条参考文献`)
      await loadReferences()
    } else {
      ElMessage.info('未抽取到新的参考文献，可能已全部存在或正文缺少参考文献段')
    }
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '自动抽取失败，请稍后重试'))
  } finally {
    extracting.value = false
  }
}

/** AI 引用意图分析：每次最多处理 20 条待分析引用，可多次执行 */
async function handleAnalyze(): Promise<void> {
  if (analyzing.value || items.value.length === 0) {
    return
  }
  analyzing.value = true
  try {
    const result = await analyzePaperReferenceIntent(props.paperId)
    if (result.analyzed > 0) {
      ElMessage.success(
        `已分析 ${result.analyzed} 条引用目的${result.pending > 0 ? `，剩余 ${result.pending} 条` : ''}`,
      )
      await loadReferences()
    } else {
      ElMessage.info(result.message || '没有待分析的引用')
    }
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '引用目的分析失败，请稍后重试'))
  } finally {
    analyzing.value = false
  }
}

async function handleDelete(item: PaperReferenceItem): Promise<void> {
  try {
    await ElMessageBox.confirm('删除后该引用记录将不再展示，确认删除？', '删除引用关系', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  deletingId.value = item.id
  try {
    await deletePaperReference(props.paperId, item.id)
    ElMessage.success('已删除')
    await loadReferences()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除失败，请稍后重试'))
  } finally {
    deletingId.value = null
  }
}

watch(() => props.paperId, loadReferences)
onMounted(loadReferences)
</script>

<template>
  <el-card shadow="never" class="reference-panel">
    <template #header>
      <div class="card-header">
        <span class="card-title">引用关系</span>
        <div class="card-actions">
          <el-button
            size="small"
            type="primary"
            plain
            :loading="analyzing"
            :disabled="items.length === 0 || extracting"
            @click="handleAnalyze"
          >
            AI 分析引用目的
          </el-button>
          <el-button size="small" :loading="extracting" @click="handleExtract">
            从正文自动抽取
          </el-button>
          <el-button size="small" @click="toggleForm">
            {{ formVisible ? '收起' : '新增引用' }}
          </el-button>
        </div>
      </div>
    </template>

    <div v-if="formVisible" class="reference-form">
      <el-alert
        v-if="formErrorMessage"
        class="form-alert"
        :title="formErrorMessage"
        type="error"
        :closable="false"
        show-icon
      />
      <el-row :gutter="12">
        <el-col :span="10">
          <el-input v-model="form.citedTitle" maxlength="1000" placeholder="被引文献标题" />
        </el-col>
        <el-col :span="8">
          <el-input v-model="form.citedDoi" maxlength="255" placeholder="被引文献 DOI" />
        </el-col>
        <el-col :span="6">
          <el-input-number
            v-model="form.citedYear"
            class="full-width"
            :min="1000"
            :max="2100"
            controls-position="right"
            placeholder="年份"
          />
        </el-col>
      </el-row>
      <el-input
        v-model="form.rawText"
        class="raw-text-input"
        type="textarea"
        :rows="2"
        maxlength="4000"
        placeholder="原始引用文本，可从参考文献列表直接粘贴"
      />
      <div class="form-actions">
        <el-button size="small" @click="toggleForm">取消</el-button>
        <el-button size="small" type="primary" :loading="submitting" @click="handleSubmit">
          保存
        </el-button>
      </div>
    </div>

    <StateWrapper
      :loading="loading"
      :error="errorMessage"
      :empty="isEmpty"
      @retry="loadReferences"
    >
      <template #loading>
        <LoadingSkeleton :rows="4" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadReferences" />
      </template>
      <template #empty>
        <EmptyState
          title="暂无引用关系"
          description="记录本文引用了哪些文献，便于追溯研究脉络"
        />
      </template>

      <ul class="reference-list">
        <li v-for="item in items" :key="item.id" class="reference-item">
          <div class="reference-main">
            <p class="reference-title">{{ item.citedTitle || '未命名被引文献' }}</p>
            <p class="reference-meta">
              <span v-if="item.citedDoi">DOI：{{ item.citedDoi }}</span>
              <span v-if="item.citedYear">· {{ item.citedYear }} 年</span>
            </p>
            <p v-if="item.rawText" class="reference-raw">{{ item.rawText }}</p>
            <div v-if="item.citationIntent" class="reference-analysis">
              <div class="analysis-tags">
                <el-tag v-if="item.corrected" size="small" type="success">已人工校正</el-tag>
                <el-tag size="small" type="info">
                  {{ CITATION_INTENT_LABELS[item.citationIntent] ?? item.citationIntent }}
                </el-tag>
                <el-tag v-if="item.relationType" size="small" effect="plain">
                  {{ CITATION_RELATION_LABELS[item.relationType] ?? item.relationType }}
                </el-tag>
                <span v-if="item.confidence !== null" class="analysis-confidence">
                  置信度 {{ Math.round(item.confidence * 100) }}%
                </span>
                <span v-if="item.evidencePage" class="analysis-page">
                  依据：第 {{ item.evidencePage }} 页
                </span>
              </div>
              <p v-if="item.analysisText" class="analysis-text">
                {{ item.analysisText }}
              </p>
              <p v-if="item.evidenceText" class="analysis-evidence">
                证据：{{ item.evidenceText }}
              </p>
            </div>
          </div>
          <div class="reference-actions">
            <el-button link type="primary" @click="openCorrect(item)">纠错</el-button>
            <el-button link @click="openHistory(item)">历史</el-button>
            <el-button
              link
              type="danger"
              :loading="deletingId === item.id"
              @click="handleDelete(item)"
            >
              删除
            </el-button>
          </div>
        </li>
      </ul>
    </StateWrapper>

    <el-dialog v-model="correctVisible" title="人工纠正引用意图" width="640px">
      <p v-if="correctTarget" class="dialog-hint">
        被引文献：{{ correctTarget.citedTitle || '未命名被引文献' }}
      </p>
      <el-form label-width="100px" label-position="left">
        <el-form-item label="引用意图">
          <el-select v-model="correctForm.citationIntent">
            <el-option
              v-for="(label, value) in CITATION_INTENT_LABELS"
              :key="value"
              :label="label"
              :value="value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="引用关系">
          <el-select v-model="correctForm.relationType" clearable placeholder="可不填">
            <el-option
              v-for="(label, value) in CITATION_RELATION_LABELS"
              :key="value"
              :label="label"
              :value="value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="分析说明">
          <el-input
            v-model="correctForm.analysisText"
            type="textarea"
            :rows="3"
            maxlength="2000"
            show-word-limit
          />
        </el-form-item>
        <el-form-item label="证据页码">
          <el-input-number v-model="correctForm.evidencePage" :min="1" :max="9999" />
        </el-form-item>
        <el-form-item label="证据原文">
          <el-input
            v-model="correctForm.evidenceText"
            type="textarea"
            :rows="3"
            maxlength="2000"
            show-word-limit
          />
        </el-form-item>
        <el-form-item label="置信度">
          <el-input-number
            v-model="correctForm.confidence"
            :min="0"
            :max="1"
            :step="0.05"
            :precision="2"
          />
        </el-form-item>
        <el-form-item label="纠错说明">
          <el-input v-model="correctForm.note" maxlength="500" placeholder="例如：原文为方法借鉴，非背景引用" />
        </el-form-item>
      </el-form>
      <p class="dialog-hint">
        人工纠错会覆盖 AI 结果并标记为「已人工校正」，修改前后的语义字段会写入历史记录。
      </p>
      <template #footer>
        <el-button @click="correctVisible = false">取消</el-button>
        <el-button type="primary" :loading="correctSaving" @click="submitCorrect">保存纠错</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="historyVisible" title="引用意图纠错历史" width="680px">
      <p v-if="historyTarget" class="dialog-hint">
        被引文献：{{ historyTarget.citedTitle || '未命名被引文献' }}
      </p>
      <LoadingSkeleton v-if="historyLoading" :rows="4" />
      <EmptyState v-else-if="historyItems.length === 0" title="暂无纠错历史" />
      <ul v-else class="history-list">
        <li v-for="record in historyItems" :key="record.id" class="history-item">
          <div class="history-head">
            <span class="history-operator">{{ record.operatorName }}</span>
            <span class="history-time">{{ formatDateTime(record.createdAt) }}</span>
          </div>
          <p v-if="record.note" class="history-note">说明：{{ record.note }}</p>
          <div class="history-diff">
            <div class="history-side">
              <span class="history-side-title">修改前</span>
              <p v-for="entry in snapshotEntries(record.before)" :key="`b-${entry.label}`">
                <span class="history-key">{{ entry.label }}：</span>{{ entry.value }}
              </p>
            </div>
            <div class="history-side">
              <span class="history-side-title">修改后</span>
              <p v-for="entry in snapshotEntries(record.after)" :key="`a-${entry.label}`">
                <span class="history-key">{{ entry.label }}：</span>{{ entry.value }}
              </p>
            </div>
          </div>
        </li>
      </ul>
    </el-dialog>
  </el-card>
</template>

<style scoped>
.reference-panel {
  margin-bottom: var(--space-4);
  border-radius: var(--radius-lg);
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.card-title {
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.card-actions {
  display: flex;
  gap: var(--space-2);
}

.reference-form {
  margin-bottom: var(--space-4);
  padding: var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.form-alert {
  margin-bottom: var(--space-2);
}

.raw-text-input {
  margin-top: var(--space-2);
}

.form-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
  margin-top: var(--space-2);
}

.full-width {
  width: 100%;
}

.reference-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.reference-item {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.reference-main {
  min-width: 0;
}

.reference-title {
  margin: 0;
  font-size: var(--font-size-base);
  color: var(--color-text-primary);
}

.reference-meta {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.reference-raw {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.reference-analysis {
  margin-top: var(--space-2);
  padding: var(--space-2);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.analysis-tags {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.analysis-confidence,
.analysis-page {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.analysis-text {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.analysis-evidence {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.reference-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex-shrink: 0;
}

.dialog-hint {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.history-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.history-item {
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  padding: var(--space-3);
}

.history-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.history-operator {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.history-time {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.history-note {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.history-diff {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-3);
  margin-top: var(--space-2);
}

.history-side {
  padding: var(--space-2);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.history-side-title {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.history-side p {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  word-break: break-word;
}

.history-key {
  color: var(--color-text-tertiary);
}
</style>
