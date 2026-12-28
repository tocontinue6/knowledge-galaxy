<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { downloadProjectFile, fetchProjectFiles, moveFile, removeFile, retryFile } from '@/api/file'
import { fetchFolders } from '@/api/folder'
import { fetchMetadataOnlyPapers, fetchPaperByFile, fetchProjectPapers, unlinkProjectPaper } from '@/api/paper'
import { fetchProject } from '@/api/project'
import { isApiError, ResultCode } from '@/request/error'
import { usePagination } from '@/composables/usePagination'
import { usePolling } from '@/composables/usePolling'
import type { FileItem, FileUploadResult, Folder } from '@/types/file'
import { formatDateTime, formatFileSize } from '@/utils/format'
import { ROOT_FOLDER_ID, ROOT_FOLDER_NAME } from '@/utils/folder'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import NavIcon from '@/components/layout/NavIcon.vue'
import FolderTreePanel from './components/FolderTreePanel.vue'
import FolderPickerDialog from './components/FolderPickerDialog.vue'
import FileUploadDialog from './components/FileUploadDialog.vue'
import IdentifierImportDialog from '@/components/import/IdentifierImportDialog.vue'
import ZoteroImportDialog from '@/components/import/ZoteroImportDialog.vue'
import ZoteroSyncDialog from '@/components/import/ZoteroSyncDialog.vue'
import ReferencePaperDialog from '@/components/reference/ReferencePaperDialog.vue'
import type { IdentifierImportResult } from '@/types/literature-extra'
import type { PaperReadingStatus, ProjectPaperItem } from '@/types/paper'

const route = useRoute()
const router = useRouter()

const folders = ref<Folder[]>([])
const records = ref<FileItem[]>([])
const loading = ref(true)
const errorMessage = ref('')
const keyword = ref('')
const currentFolderId = ref(ROOT_FOLDER_ID)
const uploadVisible = ref(false)
const identifierImportVisible = ref(false)
const zoteroImportVisible = ref(false)
const zoteroSyncVisible = ref(false)
const moveVisible = ref(false)
/** 当前文件夹下无全文的仅元数据文献（DOI / 标识符导入未获取到 PDF） */
const metadataPapers = ref<ProjectPaperItem[]>([])
const movingFile = ref<FileItem | null>(null)
/** 正在换取 paperId 的文件，用于按钮 loading，避免重复点击 */
const openingFileId = ref<number | null>(null)
/** 引用论文选择弹窗 */
const referenceDialogVisible = ref(false)
const referencePaperId = ref(0)
const referencePaperTitle = ref('')
const openingReferenceFileId = ref<number | null>(null)
const downloadingReferenceFileId = ref<number | null>(null)

const { pageNum, pageSize, total, applyPage } = usePagination()

const projectId = computed(() => Number(route.params.id ?? 0))

/** 支持从科研工作台「待阅读文献」带 readingStatus 进入，自动按阅读状态筛选项目文献 */
const readingFilter = computed<PaperReadingStatus | ''>(() => {
  const value = route.query.readingStatus
  return value === 'UNREAD' || value === 'READING' || value === 'READ' ? value : ''
})
const readingFilterLabel = computed(() => {
  switch (readingFilter.value) {
    case 'UNREAD':
      return '待阅读文献'
    case 'READING':
      return '阅读中文献'
    case 'READ':
      return '已完成阅读文献'
    default:
      return ''
  }
})
const filteredPapers = ref<ProjectPaperItem[]>([])

async function loadFilteredPapers(): Promise<void> {
  if (!readingFilter.value) {
    filteredPapers.value = []
    return
  }
  try {
    const result = await fetchProjectPapers(projectId.value, {
      readingStatus: readingFilter.value,
      pageNum: 1,
      pageSize: 100,
    })
    filteredPapers.value = result.records
  } catch {
    filteredPapers.value = []
  }
}

function clearReadingFilter(): void {
  void router.replace({ name: 'project-literature', params: { id: projectId.value } })
}

/** 打开筛选出的项目文献：解析完成后进入阅读器并携带阅读状态上下文 */
function openFilteredPaper(paper: ProjectPaperItem): void {
  if (paper.parseStatus !== 'COMPLETED') {
    ElMessage.warning('文献解析完成后才能阅读')
    return
  }
  void router.push({
    name: 'literature-read',
    params: { paperId: paper.paperId },
    query: { projectId: String(projectId.value), readingStatus: paper.readingStatus },
  })
}
/** 项目名称用作根目录展示名，加载完成前回落到“根目录” */
const projectName = ref('')
const rootFolderName = computed(() => projectName.value || ROOT_FOLDER_NAME)
const isEmpty = computed(() => !loading.value && !errorMessage.value && records.value.length === 0)
/** 存在未解析完成的文件时开启轮询，解析完成后状态自动更新为已完成/失败 */
const hasProcessingFiles = computed(() =>
  records.value.some(
    (file) =>
      file.processStatus === 'UPLOADING'
      || file.processStatus === 'UPLOADED'
      || file.processStatus === 'PROCESSING',
  ),
)
const currentFolderName = computed(() => {
  if (currentFolderId.value === ROOT_FOLDER_ID) {
    return rootFolderName.value
  }
  return folders.value.find((folder) => folder.id === currentFolderId.value)?.name ?? rootFolderName.value
})
const filteredMetadataPapers = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) {
    return metadataPapers.value
  }
  return metadataPapers.value.filter((paper) => (paper.title || '').toLowerCase().includes(kw))
})

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadFolders(): Promise<void> {
  try {
    folders.value = await fetchFolders(projectId.value)
  } catch (error) {
    folders.value = []
    ElMessage.error(resolveErrorMessage(error, '文件夹加载失败，请稍后重试'))
  }
}

/** 根目录展示项目名称，取不到时沿用默认“根目录” */
async function loadProjectName(): Promise<void> {
  try {
    const project = await fetchProject(projectId.value)
    projectName.value = project.name
  } catch {
    projectName.value = ''
  }
}

async function loadMetadataOnly(): Promise<void> {
  try {
    metadataPapers.value = await fetchMetadataOnlyPapers(projectId.value, currentFolderId.value)
  } catch {
    metadataPapers.value = []
  }
}

async function loadFiles(silent = false): Promise<void> {
  if (!silent) {
    loading.value = true
    errorMessage.value = ''
  }
  try {
    const result = await fetchProjectFiles(projectId.value, {
      folderId: currentFolderId.value,
      keyword: keyword.value,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    records.value = result.records
    applyPage(result)
  } catch (error) {
    if (!silent) {
      records.value = []
      errorMessage.value = resolveErrorMessage(error, '文件列表加载失败，请稍后重试')
    }
  } finally {
    if (!silent) {
      loading.value = false
    }
  }
  void loadMetadataOnly()
}

// 解析进行中每 2.5 秒静默刷新文件列表与文件夹树，解析完成后核心论文目录会自动出现
usePolling(hasProcessingFiles, async () => {
  await Promise.all([loadFiles(true), loadFolders()])
}, 2500)

/** 切换目录后回到第一页，根目录展示 folderId=0 的文件 */
watch(currentFolderId, () => {
  pageNum.value = 1
  void loadFiles()
})

// 关键字防抖 300ms，避免每次输入都请求
let keywordTimer = 0
watch(keyword, () => {
  window.clearTimeout(keywordTimer)
  keywordTimer = window.setTimeout(() => {
    pageNum.value = 1
    void loadFiles()
  }, 300)
})

watch(() => route.query.readingStatus, () => {
  void loadFilteredPapers()
})

onMounted(() => {
  void loadProjectName()
  void loadFolders()
  void loadFiles()
  void loadFilteredPapers()
  // 从科研工作台「导入文献」快捷操作进入时自动打开本地导入弹窗
  if (route.query.import === '1') {
    uploadVisible.value = true
  }
})

onBeforeUnmount(() => window.clearTimeout(keywordTimer))

/** 目录结构变化后刷新文件夹；若当前目录已被删除则回退到根目录 */
async function handleFolderChanged(): Promise<void> {
  await loadFolders()
  if (
    currentFolderId.value !== ROOT_FOLDER_ID &&
    !folders.value.some((folder) => folder.id === currentFolderId.value)
  ) {
    currentFolderId.value = ROOT_FOLDER_ID
  }
}

function handlePageChange(value: number): void {
  if (value === pageNum.value) {
    return
  }
  pageNum.value = value
  void loadFiles()
}

function handleSizeChange(value: number): void {
  pageSize.value = value
  pageNum.value = 1
  void loadFiles()
}

function openUpload(): void {
  uploadVisible.value = true
}

/** 导入菜单：本地导入 / 标识符导入 / 从 Zotero 导入 */
function handleImportCommand(command: string): void {
  if (command === 'local') {
    openUpload()
  } else if (command === 'identifier') {
    identifierImportVisible.value = true
  } else if (command === 'zotero') {
    zoteroImportVisible.value = true
  }
}

function handleUploaded(_result: FileUploadResult): void {
  uploadVisible.value = false
  void loadFiles()
}

function handleIdentifierImported(_result: IdentifierImportResult): void {
  void loadFiles(true)
}

function openPaperDetail(paperId: number | null): void {
  if (!paperId) {
    return
  }
  void router.push({ name: 'literature-detail', params: { paperId } })
}

/** 移除仅元数据文献与当前项目的关联（不删除文献本体） */
async function removeMetadataPaper(paper: ProjectPaperItem): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `将「${paper.title}」从当前项目移除？文献本体不会被删除，可再次关联。`,
      '移除文献',
      { type: 'warning', confirmButtonText: '移除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await unlinkProjectPaper(projectId.value, paper.paperId)
    ElMessage.success('已移除文献关联')
    void loadFiles(true)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '移除失败，请稍后重试'))
  }
}

/** Zotero 导入弹窗关闭后刷新文件列表与文件夹树 */
function handleZoteroImportClosed(): void {
  void loadFiles(true)
  void loadFolders()
}

async function handleRetry(file: FileItem): Promise<void> {
  try {
    await retryFile(file.id)
    ElMessage.success('已重新提交解析任务')
    await loadFiles()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '重试失败，请稍后重试'))
  }
}

/**
 * 进入阅读器：先用文件 id 换取 paperId，再跳转。
 * 仅解析完成的文件可读，状态未就绪时给出明确提示。
 */
async function openReader(file: FileItem): Promise<void> {
  if (file.processStatus !== 'COMPLETED') {
    ElMessage.warning('文件解析完成后才能阅读')
    return
  }
  if (openingFileId.value === file.id) {
    return
  }
  openingFileId.value = file.id
  try {
    const paper = await fetchPaperByFile(file.id)
    // 带上项目 id：阅读页据此返回项目文献，并支持把译文保存为项目知识
    await router.push({
      name: 'literature-read',
      params: { paperId: paper.id },
      query: { projectId: String(projectId.value) },
    })
  } catch (error) {
    if (isApiError(error) && error.code === ResultCode.NOT_FOUND) {
      ElMessage.error('该文件尚未解析为文献，请稍后重试')
    } else {
      ElMessage.error(resolveErrorMessage(error, '打开阅读器失败，请稍后重试'))
    }
  } finally {
    openingFileId.value = null
  }
}

/** 打开引用论文选择弹窗：先由文件 id 换取 paperId，再在当前项目上下文中加载 */
async function openReferenceDialog(file: FileItem): Promise<void> {
  if (file.processStatus !== 'COMPLETED') {
    ElMessage.warning('文件解析完成后才能提取引用论文')
    return
  }
  if (openingReferenceFileId.value === file.id) {
    return
  }
  openingReferenceFileId.value = file.id
  try {
    const paper = await fetchPaperByFile(file.id)
    referencePaperId.value = paper.id
    referencePaperTitle.value = paper.title
    referenceDialogVisible.value = true
  } catch (error) {
    if (isApiError(error) && error.code === ResultCode.NOT_FOUND) {
      ElMessage.error('该文件尚未解析为文献，请稍后重试')
    } else {
      ElMessage.error(resolveErrorMessage(error, '获取文献信息失败，请稍后重试'))
    }
  } finally {
    openingReferenceFileId.value = null
  }
}

async function handleDelete(file: FileItem): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `删除「${file.fileName}」后，其解析结果也将一并移除，且无法恢复。确认删除吗？`,
      '删除文件',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }

  try {
    await removeFile(file.id)
    ElMessage.success('文件已删除')
    // 删除当前页最后一条时回退一页，避免停留在空页
    if (records.value.length === 1 && pageNum.value > 1) {
      pageNum.value -= 1
    }
    await loadFiles()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除失败，请稍后重试'))
  }
}

function openMove(file: FileItem): void {
  movingFile.value = file
  moveVisible.value = true
}

function isReferenceDownload(file: FileItem): boolean {
  return file.source === 'REFERENCE_DOWNLOAD'
}

/** 引用论文 PDF 下载按钮：直接保存本地文件 */
async function downloadReferenceFile(file: FileItem): Promise<void> {
  if (downloadingReferenceFileId.value === file.id) {
    return
  }
  downloadingReferenceFileId.value = file.id
  try {
    const buffer = await downloadProjectFile(file.id)
    const blob = new Blob([buffer], { type: 'application/pdf' })
    const objectUrl = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = objectUrl
    link.download = file.fileName
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(objectUrl)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '引用论文下载失败，请稍后重试'))
  } finally {
    downloadingReferenceFileId.value = null
  }
}

/** 点击整行进入阅读（引用论文 PDF 解析完成后与上传 PDF 一样进入阅读器） */
function handleRowClick(file: FileItem): void {
  void openReader(file)
}

// 引用论文弹窗关闭后刷新目录树与文件列表，使新创建的“核心论文/关联文献”目录及时显示
watch(referenceDialogVisible, (visible) => {
  if (!visible && referencePaperId.value > 0) {
    void handleFolderChanged()
    void loadFiles(true)
  }
})

/** 后台批量获取全文完成后刷新当前目录，使新下载的引用论文及时出现在“关联文献”目录 */
function handleReferenceDownloadFinished(): void {
  void handleFolderChanged()
  void loadFiles(true)
}

/** 操作列「⋯」菜单 */
function handleRowCommand(command: string, file: FileItem): void {
  if (command === 'retry') {
    void handleRetry(file)
  } else if (command === 'move') {
    openMove(file)
  } else if (command === 'remove') {
    void handleDelete(file)
  }
}

async function handleMoveConfirm(folderId: number): Promise<void> {
  const file = movingFile.value
  if (!file) {
    return
  }
  try {
    await moveFile(file.id, folderId)
    ElMessage.success('文件已移动')
    moveVisible.value = false
    await loadFiles()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '移动失败，请稍后重试'))
  }
}
</script>

<template>
  <section class="files-page">
    <header class="page-header">
      <div class="header-main">
        <nav class="breadcrumb" aria-label="面包屑">
          <RouterLink to="/dashboard" class="breadcrumb-link">
            <svg
              class="breadcrumb-home"
              viewBox="0 0 24 24"
              width="15"
              height="15"
              fill="none"
              stroke="currentColor"
              stroke-width="1.7"
              stroke-linejoin="round"
              aria-hidden="true"
            >
              <path d="M4 10.5 12 4l8 6.5V20a1 1 0 0 1-1 1h-4v-6H9v6H5a1 1 0 0 1-1-1z" />
            </svg>
            工作台
          </RouterLink>
          <span class="breadcrumb-sep" aria-hidden="true">›</span>
          <RouterLink to="/projects" class="breadcrumb-link">项目</RouterLink>
          <span class="breadcrumb-sep" aria-hidden="true">›</span>
          <span class="breadcrumb-current" aria-current="page">项目文献</span>
        </nav>
        <h2 class="page-title">项目文献</h2>
        <p class="page-desc">支持本地导入 PDF / DOCX、标识符快速拉取、从 Zotero 导入或同步资料库；目录非空时无法删除。</p>
      </div>
      <div class="header-actions">
        <div class="header-stats">
          <span class="stat"><strong>{{ folders.length }}</strong> 个文件夹</span>
          <span class="stat-divider"></span>
          <span class="stat"><strong>{{ total }}</strong> 篇文献</span>
        </div>
        <el-button data-feature="project.files.sync-zotero" @click="zoteroSyncVisible = true">
          同步资料库
        </el-button>
        <el-dropdown trigger="click" @command="handleImportCommand">
          <el-button type="primary" data-feature="project.files.import">
            <template #icon>
              <NavIcon name="plus" :size="14" />
            </template>
            导入
            <span class="import-caret" aria-hidden="true">▾</span>
          </el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="local" data-feature="project.files.import.local">
                本地导入（PDF / DOCX）
              </el-dropdown-item>
              <el-dropdown-item command="identifier" data-feature="project.files.import.identifier">
                标识符导入（DOI / PMID / arXiv / ISBN / ADS）
              </el-dropdown-item>
              <el-dropdown-item command="zotero" data-feature="project.files.import.zotero">
                从 Zotero 导入
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
    </header>

    <div class="files-body">
      <el-card shadow="never" class="folder-card">
        <FolderTreePanel
          v-model:selected-id="currentFolderId"
          :project-id="projectId"
          :folders="folders"
          :root-name="rootFolderName"
          @changed="handleFolderChanged"
        />
      </el-card>

      <el-card shadow="never" class="file-card">
        <div class="toolbar">
          <div class="toolbar-path">
            <span class="toolbar-path-label">当前目录</span>
            <span class="toolbar-path-value">{{ currentFolderName }}</span>
          </div>
          <el-input
            v-model="keyword"
            class="toolbar-search"
            placeholder="搜索当前目录下的文件名"
            clearable
          />
        </div>

        <div v-if="readingFilter" class="reading-filter-panel" data-feature="project.files.reading-filter">
          <div class="reading-filter-head">
            <div class="reading-filter-heading">
              <span class="reading-filter-title">{{ readingFilterLabel }}</span>
              <span class="reading-filter-count">{{ filteredPapers.length }} 篇</span>
            </div>
            <button type="button" class="reading-filter-clear" @click="clearReadingFilter">
              清除筛选
            </button>
          </div>
          <p v-if="filteredPapers.length === 0" class="reading-filter-empty">当前筛选条件下暂无文献</p>
          <ul v-else class="reading-filter-list">
            <li v-for="(paper, index) in filteredPapers" :key="paper.paperId">
              <button type="button" class="reading-filter-item" @click="openFilteredPaper(paper)">
                <span class="reading-filter-index">{{ String(index + 1).padStart(2, '0') }}</span>
                <span class="reading-filter-content">
                  <span class="reading-filter-item-title">{{ paper.title }}</span>
                  <span class="reading-filter-item-meta">
                    <span class="reading-filter-author">
                      {{ paper.authors.length ? paper.authors.slice(0, 3).join('、') : '未知作者' }}
                    </span>
                    <span v-if="paper.publicationYear" class="reading-filter-year">
                      {{ paper.publicationYear }}
                    </span>
                  </span>
                </span>
                <span class="reading-filter-item-action">
                  阅读
                  <span class="reading-filter-arrow" aria-hidden="true">→</span>
                </span>
              </button>
            </li>
          </ul>
        </div>

        <StateWrapper
          v-if="!readingFilter || !isEmpty"
          :loading="loading"
          :error="errorMessage"
          :empty="isEmpty && !readingFilter"
          @retry="loadFiles"
        >
          <template #loading>
            <LoadingSkeleton :rows="6" />
          </template>
          <template #error>
            <ErrorState :message="errorMessage" @retry="loadFiles" />
          </template>
          <template #empty>
            <EmptyState
              title="当前目录暂无论文"
              description="点击右上角「导入」选择本地文件、DOI 或从 Zotero 导入"
            />
          </template>
          <div v-if="filteredMetadataPapers.length > 0" class="metadata-panel" data-feature="project.files.metadata-only">
            <div class="metadata-head">
              <span>仅元数据文献（无全文）</span>
              <span class="metadata-count">{{ filteredMetadataPapers.length }} 篇</span>
            </div>
            <ul class="metadata-list">
              <li v-for="paper in filteredMetadataPapers" :key="paper.paperId" class="metadata-item">
                <div class="metadata-main">
                  <div class="metadata-title">{{ paper.title }}</div>
                  <div class="metadata-meta">
                    <template v-if="paper.authors.length">{{ paper.authors.slice(0, 3).join('、') }}</template>
                    <template v-else>未知作者</template>
                    <template v-if="paper.publicationYear"> · {{ paper.publicationYear }}</template>
                    <template v-if="paper.journal"> · {{ paper.journal }}</template>
                    <template v-if="paper.doi"> · DOI: {{ paper.doi }}</template>
                  </div>
                </div>
                <div class="metadata-actions">
                  <el-button link type="primary" size="small" @click="openPaperDetail(paper.paperId)">
                    查看详情
                  </el-button>
                  <el-button link type="danger" size="small" @click="removeMetadataPaper(paper)">
                    移除
                  </el-button>
                </div>
              </li>
            </ul>
            <p class="metadata-hint">
              这些文献已导入元数据但暂无公开 PDF 全文；重复导入会被阻止，可在文献详情页查看或后续补充全文。
            </p>
          </div>
          <el-table :data="records" stripe class="file-table" @row-click="handleRowClick">
            <el-table-column label="文件名" min-width="240">
              <template #default="{ row }">
                <div class="file-cell">
                  <span class="file-badge" :class="{ 'is-reference': isReferenceDownload(row) }">
                    {{ isReferenceDownload(row) ? '引用' : 'PDF' }}
                  </span>
                  <div class="file-cell-text">
                    <div class="file-name">{{ row.fileName }}</div>
                    <div v-if="row.processStatus === 'FAILED'" class="file-error">
                      {{ row.errorMessage || '处理失败，原因未知' }}
                    </div>
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="大小" width="100">
              <template #default="{ row }">{{ formatFileSize(row.fileSize) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <template v-if="isReferenceDownload(row)">
                  <el-tag v-if="row.processStatus === 'COMPLETED'" size="small" type="info">已获取</el-tag>
                  <StatusTag v-else :status="row.processStatus" />
                </template>
                <StatusTag v-else :status="row.processStatus" />
              </template>
            </el-table-column>
            <el-table-column label="页数" width="80">
              <template #default="{ row }">{{ row.pageCount ?? '—' }}</template>
            </el-table-column>
            <el-table-column label="上传/获取时间" width="170">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="170" align="center" fixed="right">
              <template #default="{ row }">
                <div class="row-actions" @click.stop>
                  <template v-if="isReferenceDownload(row)">
                    <el-button
                      v-if="row.processStatus === 'FAILED'"
                      class="row-action-btn"
                      size="small"
                      type="primary"
                      plain
                      @click="handleRetry(row)"
                    >
                      重试
                    </el-button>
                    <el-button
                      class="row-action-btn"
                      size="small"
                      type="primary"
                      plain
                      :loading="downloadingReferenceFileId === row.id"
                      @click="downloadReferenceFile(row)"
                    >
                      下载
                    </el-button>
                  </template>
                  <template v-else>
                    <el-button
                      v-if="row.processStatus === 'COMPLETED'"
                      class="row-action-btn"
                      size="small"
                      type="primary"
                      plain
                      :loading="openingReferenceFileId === row.id"
                      @click="openReferenceDialog(row)"
                    >
                      检索
                    </el-button>
                    <el-dropdown
                      class="row-more-wrap"
                      trigger="click"
                      placement="bottom-end"
                      @command="handleRowCommand($event, row)"
                    >
                      <button type="button" class="row-more" aria-label="更多文件操作">⋯</button>
                      <template #dropdown>
                        <el-dropdown-menu>
                          <el-dropdown-item v-if="row.processStatus === 'FAILED'" command="retry">
                            重试
                          </el-dropdown-item>
                          <el-dropdown-item command="move">移动</el-dropdown-item>
                          <el-dropdown-item command="remove" divided>删除</el-dropdown-item>
                        </el-dropdown-menu>
                      </template>
                    </el-dropdown>
                  </template>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </StateWrapper>

        <div v-if="total > 0" class="pager">
          <el-pagination
            :current-page="pageNum"
            :page-size="pageSize"
            :total="total"
            :page-sizes="[10, 20, 50]"
            layout="total, sizes, prev, pager, next"
            background
            @current-change="handlePageChange"
            @size-change="handleSizeChange"
          />
        </div>
      </el-card>
    </div>

    <FileUploadDialog
      v-model:visible="uploadVisible"
      :project-id="projectId"
      :folders="folders"
      :default-folder-id="currentFolderId"
      :root-name="rootFolderName"
      @uploaded="handleUploaded"
    />

    <IdentifierImportDialog
      v-model:visible="identifierImportVisible"
      :project-id="projectId"
      :folder-id="currentFolderId"
      :folder-name="currentFolderName"
      @imported="handleIdentifierImported"
    />

    <ZoteroImportDialog
      v-model:visible="zoteroImportVisible"
      :project-id="projectId"
      @closed="handleZoteroImportClosed"
    />

    <ZoteroSyncDialog
      v-model:visible="zoteroSyncVisible"
      :project-id="projectId"
      @synced="handleZoteroImportClosed"
    />

    <FolderPickerDialog
      v-model:visible="moveVisible"
      title="移动文件"
      :folders="folders"
      :root-name="rootFolderName"
      :current-id="movingFile?.folderId ?? ROOT_FOLDER_ID"
      @confirm="handleMoveConfirm"
    />

    <ReferencePaperDialog
      v-model:visible="referenceDialogVisible"
      :project-id="projectId"
      :paper-id="referencePaperId"
      :paper-title="referencePaperTitle"
      @download-finished="handleReferenceDownloadFinished"
    />
  </section>
</template>

<style scoped>
.files-body {
  display: flex;
  align-items: flex-start;
  gap: var(--space-4);
}

.folder-card {
  flex: none;
  width: 264px;
  position: sticky;
  top: 0;
  border-radius: var(--radius-lg);
}

.file-card {
  flex: 1;
  min-width: 0;
  border-radius: var(--radius-lg);
}

.page-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-4);
  padding-bottom: var(--space-5);
  margin-bottom: var(--space-5);
  border-bottom: 1px solid var(--color-border);
}

.header-main {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
}

.breadcrumb {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  font-size: var(--font-size-base);
  line-height: 1.4;
  color: var(--color-text-tertiary);
}

.breadcrumb-link {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--color-text-secondary);
  text-decoration: none;
  transition: color var(--duration-fast) var(--ease-standard);
}

.breadcrumb-link:hover {
  color: var(--color-primary);
}

.breadcrumb-home {
  flex: none;
}

.breadcrumb-current {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.page-title {
  margin: 0;
  font-family: var(--font-family-display);
  font-size: var(--font-size-2xl);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-tight);
  letter-spacing: -0.01em;
  color: var(--color-text-primary);
}

.page-desc {
  margin: 0;
  max-width: 640px;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.header-actions {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  flex-shrink: 0;
}

.import-caret {
  margin-left: 4px;
  font-size: 10px;
  opacity: 0.8;
}

.header-stats {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.stat strong {
  margin-right: 2px;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.stat-divider {
  width: 1px;
  height: 12px;
  background-color: var(--color-border);
}

.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.toolbar-path {
  display: flex;
  align-items: baseline;
  gap: var(--space-2);
  min-width: 0;
}

.toolbar-path-label {
  font-size: var(--font-size-xs);
  letter-spacing: 0.04em;
  color: var(--color-text-tertiary);
}

.toolbar-path-value {
  font-family: var(--font-family-display);
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.toolbar-search {
  width: 260px;
  flex-shrink: 0;
}

.file-cell {
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
  min-width: 0;
}

.file-badge {
  flex-shrink: 0;
  padding: 1px 5px;
  margin-top: 2px;
  font-family: var(--font-family-mono);
  font-size: 9px;
  letter-spacing: 0.08em;
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.file-badge.is-reference {
  color: var(--color-warning, #b88230);
  background-color: var(--color-warning-soft, #fdf6ec);
  border-color: var(--color-warning-border, #f3d19e);
}

.file-cell-text {
  min-width: 0;
}

.file-name {
  color: var(--color-text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.file-error {
  margin-top: var(--space-1);
  font-size: var(--font-size-xs);
  color: var(--color-danger);
}

@media (max-width: 1180px) {
  .files-body {
    flex-direction: column;
    align-items: stretch;
  }

  .folder-card {
    width: 100%;
    position: static;
  }

  .header-stats {
    display: none;
  }
}

/* 整行可点击进入阅读，操作列放在下拉菜单中 */
.file-table :deep(.el-table__row) {
  cursor: pointer;
}

.row-actions {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-2);
  width: 100%;
  height: 28px;
  white-space: nowrap;
}

/* 「更多」菜单靠右放置，使「检索」按钮与表头「操作」保持同轴对齐 */
.row-more-wrap {
  position: absolute;
  top: 0;
  right: 0;
  display: inline-flex;
  align-items: center;
  height: 28px;
}

.row-action-btn {
  height: 28px;
  padding: 0 var(--space-3);
  font-size: var(--font-size-xs);
  border-radius: var(--radius-sm);
}

.row-more {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  padding: 0;
  font-size: var(--font-size-lg);
  line-height: 1;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: none;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  transition: color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.row-more:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-page);
  border-color: var(--color-border);
}

.reading-filter-panel {
  padding: 18px;
  margin-bottom: var(--space-5);
  background-color: var(--color-primary-light-9);
  border: 1px solid var(--color-primary-light-7);
  border-radius: var(--radius-card);
}

.reading-filter-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding-bottom: 12px;
  margin-bottom: 12px;
  border-bottom: 1px dashed var(--color-primary-light-7);
}

.reading-filter-heading {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.reading-filter-title {
  font-size: 15px;
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-primary);
}

.reading-filter-count {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 2px 10px;
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  color: var(--color-primary);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-primary-light-5);
  border-radius: 999px;
}

.reading-filter-clear {
  flex: none;
  padding: 6px 12px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition:
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.reading-filter-clear:hover {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.reading-filter-empty {
  margin: 0;
  padding: 20px 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
  text-align: center;
}

.reading-filter-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: clamp(340px, 50vh, 520px);
  padding: 0 4px 0 0;
  margin: 0;
  overflow-y: auto;
  list-style: none;
  scrollbar-width: thin;
}

.reading-filter-item {
  display: flex;
  align-items: center;
  gap: 14px;
  width: 100%;
  padding: 14px 16px;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: 10px;
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    box-shadow var(--duration-fast) var(--ease-standard),
    transform var(--duration-fast) var(--ease-standard);
}

.reading-filter-item:hover {
  border-color: var(--color-primary-light-5);
  box-shadow: 0 8px 20px rgba(41, 53, 72, 0.07);
  transform: translateY(-1px);
}

.reading-filter-index {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-radius: var(--radius-md);
}

.reading-filter-content {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.reading-filter-item-title {
  display: -webkit-box;
  overflow: hidden;
  font-size: 14px;
  font-weight: var(--font-weight-medium);
  line-height: 1.45;
  color: var(--color-text-primary);
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.reading-filter-item-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.reading-filter-author {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.reading-filter-year {
  flex: none;
  padding: 1px 7px;
  color: var(--color-secondary);
  background-color: var(--color-secondary-soft);
  border-radius: 999px;
}

.reading-filter-item-action {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 4px;
  padding: 7px 12px;
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-radius: var(--radius-md);
  transition:
    color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.reading-filter-item:hover .reading-filter-item-action {
  color: #ffffff;
  background-color: var(--color-primary);
}

.reading-filter-arrow {
  font-size: 13px;
  line-height: 1;
  transition: transform var(--duration-fast) var(--ease-standard);
}

.reading-filter-item:hover .reading-filter-arrow {
  transform: translateX(2px);
}

.metadata-panel {
  padding: var(--space-3);
  margin-bottom: var(--space-4);
  background-color: var(--color-bg-subtle);
  border: 1px dashed var(--color-border);
  border-radius: var(--radius-md);
}

.metadata-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--space-2);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.metadata-count {
  font-size: var(--font-size-xs);
  font-weight: 400;
  color: var(--color-text-tertiary);
}

.metadata-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: 0;
  margin: 0;
  list-style: none;
}

.metadata-item {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.metadata-main {
  min-width: 0;
}

.metadata-title {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  overflow-wrap: anywhere;
}

.metadata-meta {
  margin-top: 3px;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.metadata-actions {
  display: flex;
  flex: none;
  align-items: center;
}

.metadata-hint {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-4);
}
</style>
