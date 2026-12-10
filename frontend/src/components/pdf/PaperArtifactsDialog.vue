<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { createDocumentAction } from '@/api/documentAction'
import { fetchTask } from '@/api/task'
import {
  fetchTranslationSegments,
  fetchTranslations,
  resumeTranslation,
} from '@/api/translation'
import { fetchDocumentLinks } from '@/api/documentLink'
import { usePolling } from '@/composables/usePolling'
import { isApiError } from '@/request/error'
import type { DocumentLinkItem, DocumentLinkType } from '@/types/documentLink'
import type { TaskStatus } from '@/types/task'
import type { TranslationItem, TranslationSegment } from '@/types/translation'
import EmptyState from '@/components/common/EmptyState.vue'

const POLL_INTERVAL_MS = 2000
const SEGMENT_PAGE_SIZE = 50
const TARGET_LANGS = [
  { value: 'zh-CN', label: '简体中文' },
  { value: 'en-US', label: '学术英文' },
  { value: 'ja-JP', label: '日文' },
]
const LINK_TYPES: Array<{ value: DocumentLinkType | ''; label: string }> = [
  { value: '', label: '全部' },
  { value: 'REFERENCE', label: '参考文献' },
  { value: 'DOI', label: 'DOI' },
  { value: 'URL', label: '正文 URL' },
]

interface Props {
  modelValue: boolean
  projectId: number
  paperId: number
  initialTab?: 'translation' | 'links'
}

const props = withDefaults(defineProps<Props>(), { initialTab: 'translation' })
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()

const activeTab = ref<'translation' | 'links'>('translation')

/* ---------------- 译文 ---------------- */
const translations = ref<TranslationItem[]>([])
const activeTranslation = computed(() => translations.value[0] ?? null)
const targetLang = ref('zh-CN')
const translating = ref(false)
const translationTaskId = ref<number | null>(null)
const translationTaskStatus = ref<TaskStatus | ''>('')
const translationError = ref('')
const segments = ref<TranslationSegment[]>([])
const segmentTotal = ref(0)
const segmentPage = ref(1)
const segmentsLoading = ref(false)
const translationPolling = computed(() =>
  translationTaskStatus.value === 'PENDING' || translationTaskStatus.value === 'RUNNING',
)
const canResume = computed(() => {
  const current = activeTranslation.value
  return current !== null && (current.status === 'FAILED' || current.status === 'PAUSED')
})

/* ---------------- 链接 ---------------- */
const links = ref<DocumentLinkItem[]>([])
const linkTotal = ref(0)
const linkPage = ref(1)
const linkType = ref<DocumentLinkType | ''>('')
const linksLoading = ref(false)
const collecting = ref(false)
const linksTaskId = ref<number | null>(null)
const linksTaskStatus = ref<TaskStatus | ''>('')
const linksError = ref('')
const linksPolling = computed(() =>
  linksTaskStatus.value === 'PENDING' || linksTaskStatus.value === 'RUNNING',
)

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function tabLabel(type: string): string {
  return LINK_TYPES.find((item) => item.value === type)?.label ?? type
}

async function loadTranslations(): Promise<void> {
  try {
    translations.value = await fetchTranslations(props.paperId)
    const current = translations.value[0]
    if (current) {
      targetLang.value = current.targetLang
    }
  } catch (error) {
    translationError.value = messageOf(error, '译文加载失败')
  }
}

async function loadSegments(page = segmentPage.value): Promise<void> {
  const current = activeTranslation.value
  if (!current) {
    segments.value = []
    segmentTotal.value = 0
    return
  }
  segmentsLoading.value = true
  try {
    const result = await fetchTranslationSegments(props.paperId, current.id, page, SEGMENT_PAGE_SIZE)
    segments.value = result.records
    segmentTotal.value = result.total
    segmentPage.value = page
  } catch (error) {
    translationError.value = messageOf(error, '译文段落加载失败')
  } finally {
    segmentsLoading.value = false
  }
}

async function refreshTranslation(): Promise<void> {
  await loadTranslations()
  await loadSegments(1)
}

async function startTranslation(): Promise<void> {
  if (props.projectId <= 0) {
    ElMessage.warning('当前文献未关联项目，无法发起翻译')
    return
  }
  if (translating.value || translationPolling.value) {
    return
  }
  translating.value = true
  translationError.value = ''
  try {
    const result = await createDocumentAction({
      projectId: props.projectId,
      paperId: props.paperId,
      action: 'TRANSLATE',
      targetLang: targetLang.value,
    })
    if (result.cached) {
      ElMessage.success('已使用缓存译文，未重复翻译')
      await refreshTranslation()
      return
    }
    translationTaskId.value = result.taskId
    translationTaskStatus.value = result.status === 'RUNNING' ? 'RUNNING' : 'PENDING'
    await loadTranslations()
    ElMessage.success('已提交翻译任务，完成后发送站内通知')
  } catch (error) {
    translationError.value = messageOf(error, '发起翻译失败')
  } finally {
    translating.value = false
  }
}

async function resume(): Promise<void> {
  const current = activeTranslation.value
  if (!current) {
    return
  }
  translationError.value = ''
  try {
    const result = await resumeTranslation(props.paperId, current.id)
    translationTaskId.value = result.taskId
    translationTaskStatus.value = result.status === 'RUNNING' ? 'RUNNING' : 'PENDING'
    ElMessage.success('已从断点继续翻译')
  } catch (error) {
    translationError.value = messageOf(error, '续译失败')
  }
}

async function pollTranslationTask(): Promise<void> {
  if (translationTaskId.value === null) {
    return
  }
  try {
    const task = await fetchTask(translationTaskId.value)
    translationTaskStatus.value = task.status
    if (task.status === 'COMPLETED') {
      ElMessage.success('翻译完成')
      await refreshTranslation()
    } else if (task.status === 'FAILED' || task.status === 'CANCELLED') {
      translationError.value = task.errorMessage || '翻译任务未完成，可稍后继续'
      await loadTranslations()
    }
  } catch (error) {
    translationTaskStatus.value = 'FAILED'
    translationError.value = messageOf(error, '任务状态查询失败')
  }
}

async function loadLinks(page = linkPage.value): Promise<void> {
  linksLoading.value = true
  try {
    const result = await fetchDocumentLinks(props.paperId, {
      linkType: linkType.value || undefined,
      pageNum: page,
      pageSize: 20,
    })
    links.value = result.records
    linkTotal.value = result.total
    linkPage.value = page
  } catch (error) {
    linksError.value = messageOf(error, '链接加载失败')
  } finally {
    linksLoading.value = false
  }
}

async function collectLinks(): Promise<void> {
  if (props.projectId <= 0) {
    ElMessage.warning('当前文献未关联项目，无法收集链接')
    return
  }
  if (collecting.value || linksPolling.value) {
    return
  }
  collecting.value = true
  linksError.value = ''
  try {
    const result = await createDocumentAction({
      projectId: props.projectId,
      paperId: props.paperId,
      action: 'COLLECT_LINKS',
    })
    linksTaskId.value = result.taskId
    linksTaskStatus.value = result.status === 'RUNNING' ? 'RUNNING' : 'PENDING'
    ElMessage.success('已提交链接收集任务')
  } catch (error) {
    linksError.value = messageOf(error, '发起链接收集失败')
  } finally {
    collecting.value = false
  }
}

async function pollLinksTask(): Promise<void> {
  if (linksTaskId.value === null) {
    return
  }
  try {
    const task = await fetchTask(linksTaskId.value)
    linksTaskStatus.value = task.status
    if (task.status === 'COMPLETED') {
      ElMessage.success('链接收集完成')
      await loadLinks(1)
    } else if (task.status === 'FAILED' || task.status === 'CANCELLED') {
      linksError.value = task.errorMessage || '链接收集未完成'
    }
  } catch (error) {
    linksTaskStatus.value = 'FAILED'
    linksError.value = messageOf(error, '任务状态查询失败')
  }
}

usePolling(translationPolling, pollTranslationTask, POLL_INTERVAL_MS)
usePolling(linksPolling, pollLinksTask, POLL_INTERVAL_MS)

watch(
  () => props.modelValue,
  (open) => {
    if (!open) {
      return
    }
    activeTab.value = props.initialTab
    void refreshTranslation()
    void loadLinks(1)
  },
)

watch(linkType, () => {
  void loadLinks(1)
})
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="文献文档产物"
    width="860px"
    top="8vh"
    destroy-on-close
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-tabs v-model="activeTab">
      <el-tab-pane label="双语译文" name="translation">
        <div class="toolbar">
          <el-select v-model="targetLang" size="small" style="width: 140px">
            <el-option
              v-for="lang in TARGET_LANGS"
              :key="lang.value"
              :label="lang.label"
              :value="lang.value"
            />
          </el-select>
          <el-button
            size="small"
            type="primary"
            :loading="translating || translationPolling"
            :disabled="projectId <= 0"
            @click="startTranslation"
          >
            全文翻译
          </el-button>
          <el-button v-if="canResume" size="small" :loading="translationPolling" @click="resume">
            继续翻译
          </el-button>
          <span v-if="activeTranslation" class="status-text">
            {{ activeTranslation.targetLang }} · {{ activeTranslation.status }} ·
            {{ activeTranslation.translatedCount ?? 0 }}/{{ activeTranslation.segmentCount ?? 0 }} 段
          </span>
        </div>

        <p v-if="translationPolling" class="hint">后台翻译中（每 2 秒刷新），可关闭弹窗继续阅读。</p>
        <el-alert
          v-if="translationError"
          class="alert"
          :title="translationError"
          type="error"
          :closable="false"
          show-icon
        />

        <div v-if="segmentsLoading" class="hint">段落加载中…</div>
        <EmptyState
          v-else-if="segments.length === 0"
          title="暂无译文"
          description="选择目标语言后点击「全文翻译」，按段落生成双语对照。"
        />
        <div v-else class="segment-list">
          <article v-for="segment in segments" :key="segment.id" class="segment">
            <header class="segment-head">
              <span>第 {{ segment.pageNumber ?? '-' }} 页 · 段落 {{ segment.segmentIndex }}</span>
              <el-tag v-if="segment.status !== 'COMPLETED'" size="small" type="warning">
                待翻译
              </el-tag>
            </header>
            <p class="segment-source">{{ segment.sourceText }}</p>
            <p class="segment-target">{{ segment.targetText || '（尚未翻译）' }}</p>
          </article>
        </div>

        <el-pagination
          v-if="segmentTotal > SEGMENT_PAGE_SIZE"
          class="pager"
          small
          layout="prev, pager, next"
          :total="segmentTotal"
          :page-size="SEGMENT_PAGE_SIZE"
          :current-page="segmentPage"
          @current-change="loadSegments"
        />
      </el-tab-pane>

      <el-tab-pane label="文献链接" name="links">
        <div class="toolbar">
          <el-radio-group v-model="linkType" size="small">
            <el-radio-button
              v-for="item in LINK_TYPES"
              :key="item.value"
              :value="item.value"
              :label="item.value"
            >
              {{ item.label }}
            </el-radio-button>
          </el-radio-group>
          <el-button
            size="small"
            type="primary"
            :loading="collecting || linksPolling"
            :disabled="projectId <= 0"
            @click="collectLinks"
          >
            收集链接
          </el-button>
          <span class="status-text">共 {{ linkTotal }} 条</span>
        </div>

        <p v-if="linksPolling" class="hint">后台收集中（每 2 秒刷新），仅从文献内提取，不联网抓取正文。</p>
        <el-alert
          v-if="linksError"
          class="alert"
          :title="linksError"
          type="error"
          :closable="false"
          show-icon
        />

        <div v-if="linksLoading" class="hint">链接加载中…</div>
        <EmptyState
          v-else-if="links.length === 0"
          title="暂无链接"
          description="点击「收集链接」从参考文献、DOI 与正文 URL 中提取归档。"
        />
        <ul v-else class="link-list">
          <li v-for="item in links" :key="item.id" class="link-item">
            <div class="link-head">
              <el-tag size="small">{{ tabLabel(item.linkType) }}</el-tag>
              <span v-if="item.sourcePage" class="link-page">第 {{ item.sourcePage }} 页</span>
            </div>
            <p v-if="item.title" class="link-title">{{ item.title }}</p>
            <p v-if="item.doi" class="link-meta">DOI：{{ item.doi }}</p>
            <p v-if="item.url" class="link-meta">
              <a :href="item.url" target="_blank" rel="noopener noreferrer">{{ item.url }}</a>
            </p>
            <p v-if="item.rawText" class="link-raw">{{ item.rawText }}</p>
          </li>
        </ul>

        <el-pagination
          v-if="linkTotal > 20"
          class="pager"
          small
          layout="prev, pager, next"
          :total="linkTotal"
          :page-size="20"
          :current-page="linkPage"
          @current-change="loadLinks"
        />
      </el-tab-pane>
    </el-tabs>
  </el-dialog>
</template>

<style scoped>
.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.status-text {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.hint {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.alert {
  margin-bottom: var(--space-2);
}

.segment-list,
.link-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  max-height: 52vh;
  margin: 0;
  padding: 0;
  overflow-y: auto;
  list-style: none;
}

.segment {
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.segment-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.segment-source {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  line-height: 1.7;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
}

.segment-target {
  margin: var(--space-2) 0 0;
  padding-top: var(--space-2);
  font-size: var(--font-size-sm);
  line-height: 1.7;
  color: var(--color-text-primary);
  border-top: 1px dashed var(--color-border);
  white-space: pre-wrap;
}

.link-item {
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.link-head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.link-page,
.link-meta,
.link-raw {
  margin: 2px 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  word-break: break-all;
}

.link-title {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.pager {
  margin-top: var(--space-3);
  justify-content: center;
}
</style>
