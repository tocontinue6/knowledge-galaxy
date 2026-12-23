<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  fetchZoteroCollections,
  fetchZoteroConnections,
  fetchZoteroItems,
  fetchZoteroLibraries,
  startZoteroImport,
  syncZoteroConnection,
} from '@/api/zotero'
import { isApiError } from '@/request/error'
import type {
  ZoteroCollection,
  ZoteroConnection,
  ZoteroImportScopeType,
  ZoteroItemSummary,
  ZoteroLibrary,
} from '@/types/zotero'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ZoteroImportProgress from '@/components/import/ZoteroImportProgress.vue'

/**
 * 从 Zotero 导入面板：连接选择 → 文献库（个人/群组）→ 分类树 → 条目列表（分页/勾选）→ 创建导入任务。
 * 勾选条目时按所选条目导入；未勾选时按当前分类或整个文献库导入；导入进度在弹窗中轮询展示。
 */
const props = defineProps<{ projectId: number }>()

const PAGE_SIZE = 25

const connectionsLoading = ref(false)
const connectionsError = ref('')
const connections = ref<ZoteroConnection[]>([])
const activeConnectionId = ref<number | null>(null)

const librariesLoading = ref(false)
const librariesError = ref('')
const libraries = ref<ZoteroLibrary[]>([])
const activeLibraryKey = ref('')

const collectionsLoading = ref(false)
const collectionsError = ref('')
const collections = ref<ZoteroCollection[]>([])
const activeCollectionKey = ref('')

const itemsLoading = ref(false)
const itemsError = ref('')
const items = ref<ZoteroItemSummary[]>([])
const total = ref(0)
const page = ref(1)
const selectedKeys = ref<Set<string>>(new Set())

/** 导入提交状态与进度弹窗 */
const importing = ref(false)
const allowDuplicates = ref(false)
const activeJobId = ref<number | null>(null)
const jobDialogVisible = ref(false)
/** 手动增量同步状态 */
const syncing = ref(false)
let syncTimer = 0

const activeConnections = computed(() =>
  connections.value.filter((item) => item.status === 'ACTIVE'),
)
const activeConnection = computed(
  () => connections.value.find((item) => item.id === activeConnectionId.value) ?? null,
)
const activeLibrary = computed(
  () => libraries.value.find((lib) => libraryKeyOf(lib) === activeLibraryKey.value) ?? null,
)
const activeCollectionName = computed(() => {
  if (!activeCollectionKey.value) {
    return '全部文献'
  }
  return collections.value.find((item) => item.key === activeCollectionKey.value)?.name ?? '文件夹'
})
const totalPages = computed(() => Math.max(1, Math.ceil(total.value / PAGE_SIZE)))
const selectedCount = computed(() => selectedKeys.value.size)
const importButtonLabel = computed(() => {
  if (selectedCount.value > 0) {
    return `导入所选（${selectedCount.value}）`
  }
  if (activeCollectionKey.value) {
    return '导入当前文件夹'
  }
  return '导入整个文献库'
})

interface CollectionRow {
  collection: ZoteroCollection
  depth: number
}

/** Collection 扁平化为按父子层级缩进的列表；缺失父节点按顶层处理，限制深度避免异常环 */
const collectionRows = computed<CollectionRow[]>(() => {
  const byKey = new Map(collections.value.map((item) => [item.key, item]))
  const children = new Map<string | null, ZoteroCollection[]>()
  for (const item of collections.value) {
    const parent = item.parentKey && byKey.has(item.parentKey) ? item.parentKey : null
    const list = children.get(parent) ?? []
    list.push(item)
    children.set(parent, list)
  }
  const rows: CollectionRow[] = []
  const visited = new Set<string>()
  const walk = (parent: string | null, depth: number): void => {
    const list = children.get(parent) ?? []
    for (const item of list) {
      if (visited.has(item.key) || depth > 8) {
        continue
      }
      visited.add(item.key)
      rows.push({ collection: item, depth })
      walk(item.key, depth + 1)
    }
  }
  walk(null, 0)
  for (const item of collections.value) {
    if (!visited.has(item.key)) {
      rows.push({ collection: item, depth: 0 })
    }
  }
  return rows
})

function libraryKeyOf(lib: ZoteroLibrary): string {
  return `${lib.libraryType}:${lib.libraryId}`
}

function resolveError(err: unknown, fallback: string): string {
  return isApiError(err) && err.message ? err.message : fallback
}

async function loadConnections(): Promise<void> {
  connectionsLoading.value = true
  connectionsError.value = ''
  try {
    const result = await fetchZoteroConnections()
    connections.value = result.connections
    const usable = result.connections.filter((item) => item.status === 'ACTIVE')
    if (usable.length === 0) {
      activeConnectionId.value = null
      libraries.value = []
      activeLibraryKey.value = ''
      collections.value = []
      items.value = []
      total.value = 0
      return
    }
    const exists = usable.some((item) => item.id === activeConnectionId.value)
    activeConnectionId.value = exists ? activeConnectionId.value : usable[0].id
    await loadLibraries()
  } catch (err) {
    connectionsError.value = resolveError(err, '加载 Zotero 连接失败')
  } finally {
    connectionsLoading.value = false
  }
}

async function loadLibraries(): Promise<void> {
  const connectionId = activeConnectionId.value
  if (!connectionId) {
    return
  }
  librariesLoading.value = true
  librariesError.value = ''
  activeLibraryKey.value = ''
  collections.value = []
  activeCollectionKey.value = ''
  items.value = []
  total.value = 0
  selectedKeys.value = new Set()
  try {
    const result = await fetchZoteroLibraries(connectionId)
    libraries.value = result.libraries
    if (result.libraries.length > 0) {
      activeLibraryKey.value = libraryKeyOf(result.libraries[0])
      await loadLibraryContent()
    }
  } catch (err) {
    librariesError.value = resolveError(err, '加载 Zotero 文献库失败')
  } finally {
    librariesLoading.value = false
  }
}

async function loadLibraryContent(): Promise<void> {
  if (!activeConnection.value || !activeLibrary.value) {
    return
  }
  activeCollectionKey.value = ''
  page.value = 1
  selectedKeys.value = new Set()
  await Promise.all([loadCollections(), loadItems()])
}

async function loadCollections(): Promise<void> {
  const connection = activeConnection.value
  const library = activeLibrary.value
  if (!connection || !library) {
    return
  }
  collectionsLoading.value = true
  collectionsError.value = ''
  try {
    collections.value = await fetchZoteroCollections({
      integrationId: connection.id,
      libraryType: library.libraryType,
      libraryId: library.libraryId,
    })
  } catch (err) {
    collections.value = []
    collectionsError.value = resolveError(err, '加载 Collection 失败')
  } finally {
    collectionsLoading.value = false
  }
}

async function loadItems(): Promise<void> {
  const connection = activeConnection.value
  const library = activeLibrary.value
  if (!connection || !library) {
    return
  }
  itemsLoading.value = true
  itemsError.value = ''
  try {
    const result = await fetchZoteroItems({
      integrationId: connection.id,
      libraryType: library.libraryType,
      libraryId: library.libraryId,
      collectionKey: activeCollectionKey.value || undefined,
      page: page.value,
      pageSize: PAGE_SIZE,
    })
    items.value = result.items
    total.value = result.total
    page.value = result.page
  } catch (err) {
    items.value = []
    total.value = 0
    itemsError.value = resolveError(err, '加载 Zotero 条目失败')
  } finally {
    itemsLoading.value = false
  }
}

function handleConnectionChange(value: number): void {
  activeConnectionId.value = value
  void loadLibraries()
}

function handleLibraryChange(): void {
  void loadLibraryContent()
}

function selectCollection(key: string): void {
  if (activeCollectionKey.value === key) {
    return
  }
  activeCollectionKey.value = key
  page.value = 1
  void loadItems()
}

function goPage(target: number): void {
  if (target < 1 || target > totalPages.value || target === page.value || itemsLoading.value) {
    return
  }
  page.value = target
  void loadItems()
}

function toggleSelect(key: string): void {
  const next = new Set(selectedKeys.value)
  if (next.has(key)) {
    next.delete(key)
  } else {
    next.add(key)
  }
  selectedKeys.value = next
}

function clearSelection(): void {
  selectedKeys.value = new Set()
}

function itemTypeLabel(itemType: string): string {
  const labels: Record<string, string> = {
    journalArticle: '期刊论文',
    conferencePaper: '会议论文',
    book: '书籍',
    bookSection: '书籍章节',
    thesis: '学位论文',
    report: '报告',
    preprint: '预印本',
    manuscript: '手稿',
  }
  return labels[itemType] ?? itemType
}

function creatorsText(item: ZoteroItemSummary): string {
  if (item.creators.length === 0) {
    return '未知作者'
  }
  const shown = item.creators.slice(0, 3).join(', ')
  return item.creators.length > 3 ? `${shown} 等` : shown
}

function stopSyncPoll(): void {
  if (syncTimer) {
    window.clearTimeout(syncTimer)
    syncTimer = 0
  }
}

/** 同步为异步任务：轮询连接列表直到本次同步刷新了 lastSyncAt 或状态变为失败 */
function pollSync(connectionId: number, previousSyncAt: string | null, deadline: number): void {
  stopSyncPoll()
  syncTimer = window.setTimeout(async () => {
    try {
      const result = await fetchZoteroConnections()
      connections.value = result.connections
      const current = result.connections.find((item) => item.id === connectionId)
      const status = current?.lastSyncStatus
      const syncAtChanged =
        Boolean(current?.lastSyncAt) && current?.lastSyncAt !== previousSyncAt
      if (status === 'SYNCED' && syncAtChanged) {
        syncing.value = false
        ElMessage.success(current?.lastSyncMessage || '同步完成')
        return
      }
      if (status === 'FAILED') {
        syncing.value = false
        ElMessage.warning(current?.lastSyncMessage || '同步失败，请稍后重试')
        return
      }
      if (Date.now() > deadline) {
        syncing.value = false
        ElMessage.info('同步仍在进行，可稍后在设置页查看结果')
        return
      }
      pollSync(connectionId, previousSyncAt, deadline)
    } catch {
      syncing.value = false
    }
  }, 1500)
}

/** 手动触发增量同步：仅刷新已导入条目与批注，不自动导入新增条目 */
async function handleSync(): Promise<void> {
  const connection = activeConnection.value
  if (!connection || syncing.value || importing.value) {
    return
  }
  const previousSyncAt = connection.lastSyncAt
  syncing.value = true
  try {
    await syncZoteroConnection(connection.id)
    ElMessage.success('同步任务已创建，正在刷新已导入条目与批注')
    pollSync(connection.id, previousSyncAt, Date.now() + 60000)
  } catch (err) {
    syncing.value = false
    ElMessage.error(resolveError(err, '发起同步失败，请稍后重试'))
  }
}

/** 创建导入任务：勾选了条目按所选导入，否则按当前分类或整个文献库导入 */
async function handleStartImport(): Promise<void> {
  const connection = activeConnection.value
  const library = activeLibrary.value
  if (!connection || !library || importing.value) {
    return
  }
  const itemKeys = Array.from(selectedKeys.value)
  let scopeType: ZoteroImportScopeType = 'ALL'
  let collectionKey: string | undefined
  if (itemKeys.length > 0) {
    scopeType = 'ITEMS'
  } else if (activeCollectionKey.value) {
    scopeType = 'COLLECTION'
    collectionKey = activeCollectionKey.value
  }
  importing.value = true
  try {
    const result = await startZoteroImport(props.projectId, {
      integrationId: connection.id,
      libraryType: library.libraryType,
      libraryId: library.libraryId,
      scopeType,
      collectionKey,
      itemKeys: scopeType === 'ITEMS' ? itemKeys : undefined,
      includeAnnotations: true,
      allowDuplicates: allowDuplicates.value,
    })
    activeJobId.value = result.jobId
    jobDialogVisible.value = true
    ElMessage.success('导入任务已创建，正在后台执行')
  } catch (err) {
    ElMessage.error(resolveError(err, '创建导入任务失败，请稍后重试'))
  } finally {
    importing.value = false
  }
}

onMounted(() => {
  void loadConnections()
})

onBeforeUnmount(() => {
  stopSyncPoll()
})
</script>

<template>
  <div class="zotero-import" data-feature="zotero.import.panel">
    <el-alert
      v-if="connectionsError"
      :title="connectionsError"
      type="error"
      :closable="false"
      show-icon
      class="panel-alert"
    />
    <LoadingSkeleton v-if="connectionsLoading" :rows="4" />

    <div v-else-if="activeConnections.length === 0" class="not-connected">
      <EmptyState
        title="尚未连接 Zotero 文献库"
        description="连接 Zotero 后可在此浏览文献库与分类，选择要导入的论文；不连接也不影响本地上传与阅读。"
      />
      <RouterLink to="/settings/security">
        <el-button type="primary" size="small" data-feature="zotero.import.goto-connect">
          去连接 Zotero
        </el-button>
      </RouterLink>
    </div>

    <template v-else>
      <div class="zotero-toolbar">
        <div class="toolbar-field">
          <span class="field-label">Zotero 账号</span>
          <el-select
            :model-value="activeConnectionId"
            size="small"
            class="account-select"
            @change="handleConnectionChange"
          >
            <el-option
              v-for="item in activeConnections"
              :key="item.id"
              :label="item.externalUsername || `Zotero 用户 ${item.externalUserId}`"
              :value="item.id"
            />
          </el-select>
        </div>
        <div class="toolbar-field">
          <span class="field-label">文献库</span>
          <el-select
            v-model="activeLibraryKey"
            size="small"
            class="library-select"
            :loading="librariesLoading"
            :disabled="libraries.length === 0"
            @change="handleLibraryChange"
          >
            <el-option
              v-for="lib in libraries"
              :key="libraryKeyOf(lib)"
              :label="`${lib.name}（${lib.libraryType === 'GROUP' ? '群组' : '个人'}）`"
              :value="libraryKeyOf(lib)"
            />
          </el-select>
        </div>
        <div class="toolbar-actions">
          <span v-if="selectedCount > 0" class="selected-hint">已选 {{ selectedCount }} 篇</span>
          <el-button v-if="selectedCount > 0" size="small" link @click="clearSelection">
            清空选择
          </el-button>
          <el-checkbox
            v-model="allowDuplicates"
            size="small"
            data-feature="zotero.import.allow-duplicates"
          >
            允许疑似重复导入
          </el-checkbox>
          <el-button
            size="small"
            type="primary"
            :loading="importing"
            :disabled="!activeConnection || !activeLibrary"
            data-feature="zotero.import.start"
            @click="handleStartImport"
          >
            {{ importButtonLabel }}
          </el-button>
          <el-button
            v-if="activeConnection"
            size="small"
            :loading="syncing"
            data-feature="zotero.import.sync"
            @click="handleSync"
          >
            立即同步
          </el-button>
          <el-button size="small" :loading="librariesLoading" @click="loadConnections">
            刷新
          </el-button>
        </div>
      </div>

      <el-alert
        v-if="librariesError"
        :title="librariesError"
        type="error"
        :closable="false"
        show-icon
        class="panel-alert"
      />

      <div class="zotero-body">
        <aside class="collection-pane">
          <div class="pane-head">
            <span class="pane-title">文件夹（分类）</span>
            <el-button link size="small" :loading="collectionsLoading" @click="loadCollections">
              刷新
            </el-button>
          </div>
          <el-alert
            v-if="collectionsError"
            :title="collectionsError"
            type="error"
            :closable="false"
            show-icon
            class="pane-alert"
          />
          <LoadingSkeleton v-else-if="collectionsLoading" :rows="4" />
          <ul v-else class="collection-list">
            <li>
              <button
                type="button"
                class="collection-item"
                :class="{ 'is-active': activeCollectionKey === '' }"
                @click="selectCollection('')"
              >
                全部文献
              </button>
            </li>
            <li v-for="row in collectionRows" :key="row.collection.key">
              <button
                type="button"
                class="collection-item"
                :class="{ 'is-active': activeCollectionKey === row.collection.key }"
                :style="{ paddingLeft: `${10 + row.depth * 14}px` }"
                :title="row.collection.name"
                @click="selectCollection(row.collection.key)"
              >
                {{ row.collection.name }}
              </button>
            </li>
          </ul>
        </aside>

        <div class="items-pane">
          <div class="pane-head">
            <span class="pane-title">{{ activeCollectionName }}</span>
            <span class="items-count">共 {{ total }} 条</span>
          </div>
          <el-alert
            v-if="itemsError"
            :title="itemsError"
            type="error"
            :closable="false"
            show-icon
            class="pane-alert"
          />
          <LoadingSkeleton v-else-if="itemsLoading && items.length === 0" :rows="6" />
          <EmptyState
            v-else-if="items.length === 0"
            title="没有文献"
            description="当前文件夹下没有可导入的 Zotero 文献"
          />
          <ul v-else class="item-list">
            <li
              v-for="item in items"
              :key="item.key"
              class="item-row"
              :class="{ 'is-selected': selectedKeys.has(item.key) }"
            >
              <el-checkbox
                :model-value="selectedKeys.has(item.key)"
                @change="toggleSelect(item.key)"
              />
              <div class="item-main">
                <p class="item-title" :title="item.title">{{ item.title }}</p>
                <p class="item-meta">
                  <span>{{ creatorsText(item) }}</span>
                  <span v-if="item.year">· {{ item.year }}</span>
                  <span v-if="item.publicationTitle">· {{ item.publicationTitle }}</span>
                  <span class="item-type">{{ itemTypeLabel(item.itemType) }}</span>
                </p>
                <p v-if="item.doi" class="item-doi">DOI：{{ item.doi }}</p>
              </div>
            </li>
          </ul>
          <div v-if="total > PAGE_SIZE" class="pager">
            <el-button
              size="small"
              :disabled="page <= 1 || itemsLoading"
              @click="goPage(page - 1)"
            >
              上一页
            </el-button>
            <span class="pager-info">第 {{ page }} / {{ totalPages }} 页</span>
            <el-button
              size="small"
              :disabled="page >= totalPages || itemsLoading"
              @click="goPage(page + 1)"
            >
              下一页
            </el-button>
          </div>
        </div>
      </div>
    </template>

    <el-dialog v-model="jobDialogVisible" title="Zotero 导入进度" width="720px" append-to-body>
      <ZoteroImportProgress v-if="activeJobId" :job-id="activeJobId" />
    </el-dialog>
  </div>
</template>

<style scoped>
.zotero-import {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.panel-alert,
.pane-alert {
  margin-bottom: var(--space-2);
}

.not-connected {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-6) 0;
}

.zotero-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
}

.toolbar-field {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.field-label {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  white-space: nowrap;
}

.account-select {
  width: 180px;
}

.library-select {
  width: 220px;
}

.toolbar-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-left: auto;
}

.selected-hint {
  font-size: var(--font-size-xs);
  color: var(--color-primary);
}

.zotero-body {
  display: flex;
  gap: var(--space-4);
  min-height: 380px;
}

.collection-pane {
  flex: none;
  width: 210px;
  padding-right: var(--space-3);
  border-right: 1px solid var(--color-border);
}

.items-pane {
  flex: 1;
  min-width: 0;
}

.pane-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
}

.pane-title {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.items-count {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.collection-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 0;
  margin: 0;
  list-style: none;
}

.collection-item {
  display: block;
  width: 100%;
  padding: 6px 10px;
  overflow: hidden;
  font-family: inherit;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  text-align: left;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.collection-item:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
}

.collection-item.is-active {
  color: var(--color-primary);
  background-color: var(--color-bg-subtle);
  font-weight: var(--font-weight-medium);
}

.item-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: 0;
  margin: 0;
  list-style: none;
}

.item-row {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition: border-color var(--duration-fast) var(--ease-standard);
}

.item-row:hover {
  border-color: var(--color-border-strong, var(--color-border));
}

.item-row.is-selected {
  border-color: var(--color-primary);
  background-color: var(--color-bg-subtle);
}

.item-main {
  flex: 1;
  min-width: 0;
}

.item-title {
  margin: 0;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  line-height: 1.5;
  color: var(--color-text-primary);
  overflow-wrap: anywhere;
}

.item-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  margin: 4px 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.item-type {
  padding: 0 6px;
  margin-left: 4px;
  background-color: var(--color-bg-subtle);
  border-radius: 999px;
}

.item-doi {
  margin: 2px 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.pager {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-3);
  margin-top: var(--space-3);
}

.pager-info {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
