<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { PDFDocumentProxy } from 'pdfjs-dist'
import { downloadPaperPdf, fetchPaper, fetchPaperOutline, updateProjectPaper } from '@/api/paper'
import {
  createPaperAnnotation,
  deletePaperAnnotation,
  fetchPaperAnnotations,
  updatePaperAnnotation,
} from '@/api/annotation'
import type { OutlineItem, Paper, ProjectPaperUpdatePayload } from '@/types/paper'
import type {
  AnnotationColor,
  AssistAction,
  PaperAnnotation,
  PdfTextSelection,
  SelectionToolbarAction,
} from '@/types/annotation'
import { isApiError } from '@/request/error'
import { loadPdfDocument } from '@/utils/pdf'
import ErrorState from '@/components/common/ErrorState.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import PdfAiPanel from '@/components/pdf/PdfAiPanel.vue'
import PdfCanvas from '@/components/pdf/PdfCanvas.vue'
import PdfOutlinePanel from '@/components/pdf/PdfOutlinePanel.vue'
import PdfToolbar from '@/components/pdf/PdfToolbar.vue'
import DocxReaderPanel from '@/components/docx/DocxReaderPanel.vue'

/** 缩放步长与上下限，1 表示铺满可用宽度（适应宽度） */
const ZOOM_STEP = 0.1
const MIN_ZOOM = 0.5
const MAX_ZOOM = 3
/** 翻页写阅读进度的防抖时长 */
const PROGRESS_SAVE_DELAY = 600

const route = useRoute()
const router = useRouter()

const paperId = computed(() => Number(route.params.paperId ?? 0))
/** 项目文献页进入时携带的项目 id，用于回写本项目内的阅读状态与进度 */
const projectId = computed(() => {
  const raw = route.query.projectId
  const value = Array.isArray(raw) ? raw[0] : raw
  return Number(value ?? 0) || 0
})
/** 进入时的阅读状态，仅用于判断是否需要从「未读」置为「阅读中」 */
const initialReadingStatus = computed(() =>
  typeof route.query.readingStatus === 'string' ? route.query.readingStatus : '',
)
/** 从摘要证据跳转进入时的目标页，页码为 PDF 物理页序号 */
const initialPage = computed(() => {
  const raw = route.query.page
  const value = Number(Array.isArray(raw) ? raw[0] : raw)
  return Number.isFinite(value) && value > 0 ? Math.trunc(value) : 0
})
/** DOCX 引用跳转目标段落序号（1 起） */
const initialParagraph = computed(() => {
  const raw = route.query.paragraph
  const value = Number(Array.isArray(raw) ? raw[0] : raw)
  return Number.isFinite(value) && value > 0 ? Math.trunc(value) : 0
})

const paper = shallowRef<Paper | null>(null)
const paperLoading = ref(true)
const paperError = ref('')

const outline = ref<OutlineItem[]>([])
const outlineLoading = ref(false)
const outlineError = ref('')

const pdfDoc = shallowRef<PDFDocumentProxy | null>(null)
const pdfLoading = ref(false)
const pdfError = ref('')
/** Mock 数据源不提供真实 PDF 二进制时置为 true，跳过渲染但保留翻页能力 */
const pdfSkipped = ref(false)

const pageNumber = ref(1)
const zoom = ref(1)

/** 批注：一次加载该文献下当前用户的全部批注，页内过滤交由 PdfCanvas 处理 */
const annotations = ref<PaperAnnotation[]>([])
const annotationsLoading = ref(false)
const annotationsError = ref('')
const activeAnnotationId = ref<number | null>(null)

/** 当前选中文本，AI 面板与高亮弹窗共用 */
const selection = ref<PdfTextSelection | null>(null)
const selectedText = computed(() => selection.value?.text ?? '')

const annotationDialogVisible = ref(false)
const annotationSubmitting = ref(false)
const editingAnnotationId = ref<number | null>(null)
const deletingAnnotationId = ref<number | null>(null)
/** 打开弹窗时锁定选区：弹窗期间浏览器选区会被清空，坐标不能丢 */
const pendingSelection = ref<PdfTextSelection | null>(null)
const annotationForm = reactive<{ comment: string; color: AnnotationColor }>({
  comment: '',
  color: 'INK',
})

/** AI 面板对外能力：由 PdfAiPanel 的 defineExpose 暴露，工具条动作转发到这里 */
interface PdfAiPanelHandle {
  run: (action: AssistAction) => Promise<void>
  saveAsKnowledge: () => Promise<void>
}

const aiPanelRef = ref<PdfAiPanelHandle | null>(null)

/** 总页数优先取 PDF 实际页数，未渲染时回落到文献契约中的 pageCount */
const pageCount = computed(() => pdfDoc.value?.numPages || paper.value?.pageCount || 0)
const unparsed = computed(() => !!paper.value && paper.value.parseStatus !== 'COMPLETED')
const metaLine = computed(() => {
  const item = paper.value
  if (!item) {
    return ''
  }
  const parts: string[] = []
  if (item.authors.length > 0) {
    parts.push(item.authors.join('、'))
  }
  if (item.journal) {
    parts.push(item.journal)
  }
  if (item.publicationYear) {
    parts.push(String(item.publicationYear))
  }
  return parts.join(' · ')
})

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

let progressTimer = 0

/** 阅读进度与阅读状态属辅助信息，写入失败静默忽略，不打断阅读 */
async function syncReadingProgress(patch: ProjectPaperUpdatePayload): Promise<void> {
  if (!projectId.value) {
    return
  }
  try {
    await updateProjectPaper(projectId.value, paperId.value, patch)
  } catch {
    // 静默忽略：进度回写失败不影响阅读
  }
}

/** 首次打开未读文献时置为阅读中；已读或阅读中不覆盖 */
async function markReadingIfUnread(): Promise<void> {
  if (initialReadingStatus.value !== 'UNREAD') {
    return
  }
  await syncReadingProgress({ readingStatus: 'READING' })
}

/** 翻页写进度做防抖，避免连续翻页产生大量请求 */
function scheduleProgressSave(): void {
  if (!projectId.value) {
    return
  }
  window.clearTimeout(progressTimer)
  progressTimer = window.setTimeout(() => {
    void syncReadingProgress({ lastReadPage: pageNumber.value })
  }, PROGRESS_SAVE_DELAY)
}

/** 目录加载失败单独提示，不阻塞 PDF 阅读 */
async function loadOutline(): Promise<void> {
  outlineLoading.value = true
  outlineError.value = ''
  try {
    outline.value = await fetchPaperOutline(paperId.value)
  } catch (error) {
    outline.value = []
    outlineError.value = resolveErrorMessage(error, '目录加载失败，请稍后重试')
  } finally {
    outlineLoading.value = false
  }
}

/** 批注加载失败只影响侧栏，不影响 PDF 阅读 */
async function loadAnnotations(): Promise<void> {
  if (!paperId.value) {
    return
  }
  annotationsLoading.value = true
  annotationsError.value = ''
  try {
    annotations.value = await fetchPaperAnnotations(paperId.value)
  } catch (error) {
    annotations.value = []
    annotationsError.value = resolveErrorMessage(error, '批注加载失败，请稍后重试')
  } finally {
    annotationsLoading.value = false
  }
}

/** PDF 内选区变化：更新当前选中文本，工具条由 PdfCanvas 自己管理 */
function handleSelection(next: PdfTextSelection): void {
  selection.value = next
}

/** 工具条 AI 动作：交给右侧 AI 面板执行，保存为知识同样复用面板逻辑 */
function handleSelectionAction(action: SelectionToolbarAction): void {
  if (!selection.value) {
    return
  }
  if (action === 'SAVE') {
    void aiPanelRef.value?.saveAsKnowledge()
    return
  }
  void aiPanelRef.value?.run(action)
}

/** 高亮：先打开批注弹窗，确认后才落库，避免误点产生脏数据 */
function handleHighlight(): void {
  const current = selection.value
  if (!current) {
    return
  }
  editingAnnotationId.value = null
  pendingSelection.value = current
  annotationForm.comment = ''
  annotationForm.color = 'INK'
  annotationDialogVisible.value = true
}

/** 编辑批注：只允许修改评论与颜色，引用与位置保持不变 */
function openEditAnnotation(annotation: PaperAnnotation): void {
  editingAnnotationId.value = annotation.id
  pendingSelection.value = {
    text: annotation.quote ?? '',
    pageNumber: annotation.pageNumber,
    rects: annotation.rects,
  }
  annotationForm.comment = annotation.comment ?? ''
  annotationForm.color = annotation.color
  annotationDialogVisible.value = true
}

async function submitAnnotation(): Promise<void> {
  const current = pendingSelection.value
  if (!current || annotationSubmitting.value) {
    return
  }
  annotationSubmitting.value = true
  try {
    if (editingAnnotationId.value) {
      await updatePaperAnnotation(editingAnnotationId.value, {
        comment: annotationForm.comment.trim() || null,
        color: annotationForm.color,
      })
      ElMessage.success('批注已更新')
    } else {
      await createPaperAnnotation(paperId.value, {
        pageNumber: current.pageNumber,
        quote: current.text,
        comment: annotationForm.comment.trim() || null,
        color: annotationForm.color,
        rects: current.rects,
      })
      ElMessage.success('批注已添加')
    }
    annotationDialogVisible.value = false
    editingAnnotationId.value = null
    pendingSelection.value = null
    await loadAnnotations()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '批注保存失败，请稍后重试'))
  } finally {
    annotationSubmitting.value = false
  }
}

/** 点击页内高亮：跳转到批注所在页并在列表中标记 */
function focusAnnotation(annotation: PaperAnnotation): void {
  activeAnnotationId.value = annotation.id
  goToPage(annotation.pageNumber)
}

async function removeAnnotation(annotation: PaperAnnotation): Promise<void> {
  try {
    await ElMessageBox.confirm('删除后该批注将不再显示，确认删除？', '删除批注', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  deletingAnnotationId.value = annotation.id
  try {
    await deletePaperAnnotation(annotation.id)
    ElMessage.success('批注已删除')
    if (activeAnnotationId.value === annotation.id) {
      activeAnnotationId.value = null
    }
    await loadAnnotations()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除失败，请稍后重试'))
  } finally {
    deletingAnnotationId.value = null
  }
}

async function destroyPdf(): Promise<void> {
  const doc = pdfDoc.value
  pdfDoc.value = null
  if (doc) {
    // 通过 loadingTask 销毁可同时释放页面资源与 worker，避免内存泄漏
    await doc.loadingTask.destroy()
  }
}

/** 加载 PDF 二进制：空缓冲区说明数据源未提供文件流，降级为提示 */
async function loadPdf(fileId: number): Promise<void> {
  await destroyPdf()
  pdfError.value = ''
  pdfSkipped.value = false
  pdfLoading.value = true
  try {
    const buffer = await downloadPaperPdf(fileId)
    if (buffer.byteLength === 0) {
      pdfSkipped.value = true
      return
    }
    pdfDoc.value = await loadPdfDocument(buffer)
  } catch (error) {
    pdfError.value = resolveErrorMessage(error, 'PDF 文件加载失败，请稍后重试')
  } finally {
    pdfLoading.value = false
  }
}

async function loadPaper(): Promise<void> {
  paperLoading.value = true
  paperError.value = ''
  paper.value = null
  outline.value = []
  annotations.value = []
  annotationsError.value = ''
  activeAnnotationId.value = null
  selection.value = null
  pageNumber.value = 1
  zoom.value = 1
  await destroyPdf()

  try {
    const result = await fetchPaper(paperId.value)
    paper.value = result
    // 元数据到手先渲染框架，PDF 二进制在中间区域单独展示加载态
    paperLoading.value = false
    if (result.parseStatus !== 'COMPLETED') {
      return
    }
    // DOCX 走段落阅读器，不加载 PDF 二进制与目录
    if (result.fileType === 'DOCX') {
      void markReadingIfUnread()
      return
    }
    if (initialPage.value > 0) {
      pageNumber.value = Math.min(Math.max(initialPage.value, 1), result.pageCount ?? initialPage.value)
    }
    void markReadingIfUnread()
    void loadOutline()
    void loadAnnotations()
    await loadPdf(result.fileId)
  } catch (error) {
    paperError.value = resolveErrorMessage(error, '文献加载失败，请稍后重试')
  } finally {
    paperLoading.value = false
  }
}

/** 页码统一为 PDF 物理页序号（1 起），越界自动收敛 */
function goToPage(target: number): void {
  if (pageCount.value <= 0) {
    return
  }
  const next = Math.min(Math.max(Math.trunc(target), 1), pageCount.value)
  if (next === pageNumber.value) {
    return
  }
  pageNumber.value = next
  scheduleProgressSave()
}

function prevPage(): void {
  goToPage(pageNumber.value - 1)
}

function nextPage(): void {
  goToPage(pageNumber.value + 1)
}

function zoomIn(): void {
  zoom.value = Math.min(Number((zoom.value + ZOOM_STEP).toFixed(2)), MAX_ZOOM)
}

function zoomOut(): void {
  zoom.value = Math.max(Number((zoom.value - ZOOM_STEP).toFixed(2)), MIN_ZOOM)
}

function fitWidth(): void {
  zoom.value = 1
}

/** 从项目文献页进入时返回项目文献，否则返回全局文献列表 */
function backToLiterature(): void {
  if (projectId.value) {
    void router.push(`/projects/${projectId.value}/literature`)
    return
  }
  void router.push({ name: 'literature' })
}

// 翻页后旧选区已失效，清空避免 AI 面板继续展示上一页文本
watch(pageNumber, () => {
  selection.value = null
})

onMounted(() => {
  void loadPaper()
})

onBeforeUnmount(() => {
  window.clearTimeout(progressTimer)
  void destroyPdf()
})
</script>

<template>
  <DocxReaderPanel
    v-if="paper && paper.fileType === 'DOCX'"
    :paper="paper"
    :project-id="projectId"
    :initial-paragraph="initialParagraph"
  />
  <section v-else class="reader-page">
    <div v-if="paperLoading" class="reader-state">
      <LoadingSkeleton :rows="8" />
    </div>

    <div v-else-if="paperError" class="reader-state">
      <ErrorState :message="paperError" @retry="loadPaper" />
      <el-button class="state-back" size="small" @click="backToLiterature">返回文献列表</el-button>
    </div>

    <div v-else-if="unparsed" class="reader-state">
      <EmptyState
        title="文献尚未解析完成"
        description="请等待解析任务结束后再进入阅读器，或前往任务中心查看进度"
      />
      <el-button class="state-back" size="small" @click="backToLiterature">返回文献列表</el-button>
    </div>

    <template v-else-if="paper">
      <header class="reader-header">
        <div class="reader-heading">
          <h2 class="reader-title">{{ paper.title }}</h2>
          <p v-if="metaLine" class="reader-meta">{{ metaLine }}</p>
        </div>
        <el-button size="small" @click="backToLiterature">返回文献列表</el-button>
      </header>

      <div class="reader-body">
        <aside class="reader-outline">
          <PdfOutlinePanel
            :items="outline"
            :active-page="pageNumber"
            :loading="outlineLoading"
            :error="outlineError"
            @select="goToPage"
            @retry="loadOutline"
          />
        </aside>

        <div class="reader-main">
          <PdfToolbar
            :page-number="pageNumber"
            :page-count="pageCount"
            :zoom="zoom"
            @prev="prevPage"
            @next="nextPage"
            @goto="goToPage"
            @zoom-in="zoomIn"
            @zoom-out="zoomOut"
            @fit-width="fitWidth"
          />
          <div class="reader-canvas">
            <PdfCanvas
              v-if="pdfDoc"
              :doc="pdfDoc"
              :page-number="pageNumber"
              :zoom="zoom"
              :annotations="annotations"
              @selection="handleSelection"
              @select-annotation="focusAnnotation"
              @action="handleSelectionAction"
              @highlight="handleHighlight"
            />
            <div v-else-if="pdfLoading" class="canvas-placeholder">
              <LoadingSkeleton :rows="6" />
            </div>
            <div v-else-if="pdfError" class="canvas-placeholder">
              <p class="placeholder-title">PDF 加载失败</p>
              <p class="placeholder-desc">{{ pdfError }}</p>
              <div class="placeholder-actions">
                <el-button size="small" type="primary" plain @click="loadPdf(paper.fileId)">
                  重新加载
                </el-button>
                <el-button size="small" @click="backToLiterature">返回文献列表</el-button>
              </div>
            </div>
            <div v-else-if="pdfSkipped" class="canvas-placeholder">
              <p class="placeholder-title">已跳过 PDF 渲染</p>
              <p class="placeholder-desc">
                当前数据源未提供 PDF 文件流（Mock 数据不含二进制），页码、目录与工具栏仍可使用。
              </p>
            </div>
            <div v-else class="canvas-placeholder">
              <EmptyState title="没有可显示的页面" description="该文献暂无可渲染的 PDF 内容" />
            </div>
          </div>
        </div>

        <aside class="reader-ai">
          <div class="reader-ai-panel">
            <PdfAiPanel
              ref="aiPanelRef"
              :paper-id="paperId"
              :page-number="pageNumber"
              :project-id="projectId"
              :selected-text="selectedText"
              :rects="selection?.rects ?? []"
              @jump-page="goToPage"
            />
          </div>

          <section class="reader-annotations">
            <header class="annotation-header">
              <span class="annotation-title">批注</span>
              <span class="annotation-count">{{ annotations.length }} 条</span>
            </header>
            <div class="annotation-body">
              <LoadingSkeleton v-if="annotationsLoading" :rows="3" />
              <ErrorState
                v-else-if="annotationsError"
                :message="annotationsError"
                @retry="loadAnnotations"
              />
              <EmptyState
                v-else-if="annotations.length === 0"
                title="暂无批注"
                description="选中文本后点击「高亮」即可添加批注"
              />
              <ul v-else class="annotation-list">
                <li
                  v-for="item in annotations"
                  :key="item.id"
                  class="annotation-item"
                  :class="{ 'is-active': activeAnnotationId === item.id }"
                  @click="focusAnnotation(item)"
                >
                  <div class="annotation-meta">
                    <span class="annotation-page">第 {{ item.pageNumber }} 页</span>
                    <span class="annotation-color">{{ item.color === 'GRAY' ? '灰色' : '墨色' }}</span>
                  </div>
                  <p v-if="item.quote" class="annotation-quote">{{ item.quote }}</p>
                  <p v-if="item.comment" class="annotation-comment">{{ item.comment }}</p>
                  <div class="annotation-actions">
                    <el-button link type="primary" size="small" @click.stop="openEditAnnotation(item)">
                      编辑
                    </el-button>
                    <el-button
                      link
                      type="danger"
                      size="small"
                      :loading="deletingAnnotationId === item.id"
                      @click.stop="removeAnnotation(item)"
                    >
                      删除
                    </el-button>
                  </div>
                </li>
              </ul>
            </div>
          </section>
        </aside>
      </div>

      <el-dialog
        v-model="annotationDialogVisible"
        :title="editingAnnotationId ? '编辑批注' : '添加高亮批注'"
        width="440px"
        append-to-body
      >
        <div class="annotation-dialog">
          <p class="dialog-label">选中文本</p>
          <p class="dialog-quote">{{ pendingSelection?.text }}</p>
          <p class="dialog-label">批注内容</p>
          <el-input
            v-model="annotationForm.comment"
            type="textarea"
            :rows="3"
            maxlength="2000"
            show-word-limit
            placeholder="记录你的想法，可留空仅做高亮"
          />
          <p class="dialog-label">高亮颜色</p>
          <el-radio-group v-model="annotationForm.color" size="small">
            <el-radio value="INK">墨色</el-radio>
            <el-radio value="GRAY">灰色</el-radio>
          </el-radio-group>
        </div>
        <template #footer>
          <el-button size="small" @click="annotationDialogVisible = false">取消</el-button>
          <el-button
            size="small"
            type="primary"
            :loading="annotationSubmitting"
            @click="submitAnnotation"
          >
            {{ editingAnnotationId ? '保存修改' : '保存批注' }}
          </el-button>
        </template>
      </el-dialog>
    </template>
  </section>
</template>

<style scoped>
.reader-page {
  display: flex;
  flex-direction: column;
  height: calc(100vh - var(--layout-header-height) - var(--layout-content-padding) * 2);
  min-height: 560px;
}

.reader-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-3);
}

.state-back {
  align-self: center;
}

.reader-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  padding-bottom: var(--space-4);
}

.reader-heading {
  min-width: 0;
}

.reader-title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-xl);
  color: var(--color-text-primary);
}

.reader-meta {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.reader-body {
  display: flex;
  flex: 1;
  gap: var(--space-4);
  min-height: 0;
}

.reader-outline {
  flex: none;
  width: 220px;
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.reader-main {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.reader-canvas {
  flex: 1;
  min-height: 0;
  padding: 0 var(--space-4);
  overflow: auto;
  background-color: var(--color-bg-subtle);
}

.reader-ai {
  display: flex;
  flex: none;
  flex-direction: column;
  width: 280px;
  min-height: 0;
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.reader-ai-panel {
  flex: 1;
  min-height: 0;
  overflow: auto;
}

.reader-annotations {
  display: flex;
  flex: none;
  flex-direction: column;
  max-height: 42%;
  border-top: 1px solid var(--color-border);
}

.annotation-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-4);
  border-bottom: 1px solid var(--color-border);
}

.annotation-title {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
}

.annotation-count {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.annotation-body {
  flex: 1;
  min-height: 0;
  padding: var(--space-2);
  overflow: auto;
}

.annotation-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.annotation-item {
  padding: var(--space-2) var(--space-3);
  cursor: pointer;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.annotation-item:hover {
  background-color: var(--color-bg-hover);
}

.annotation-item.is-active {
  background-color: var(--color-primary-soft);
}

.annotation-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.annotation-quote,
.annotation-comment {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  overflow-wrap: anywhere;
}

.annotation-comment {
  color: var(--color-text-primary);
}

.annotation-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-1);
  margin-top: var(--space-1);
}

.annotation-dialog {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.dialog-label {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.dialog-quote {
  margin: 0;
  max-height: 120px;
  padding: var(--space-2) var(--space-3);
  overflow: auto;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.canvas-placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-9) var(--space-6);
  text-align: center;
}

.placeholder-title {
  margin: 0;
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
}

.placeholder-desc {
  margin: 0;
  max-width: 420px;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.placeholder-actions {
  display: flex;
  gap: var(--space-2);
  margin-top: var(--space-2);
}
</style>
