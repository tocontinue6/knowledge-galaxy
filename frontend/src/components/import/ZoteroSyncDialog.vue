<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  fetchZoteroCollections,
  fetchZoteroConnections,
  fetchZoteroLibraries,
  startZoteroImport,
} from '@/api/zotero'
import { isApiError } from '@/request/error'
import type { ZoteroCollection, ZoteroConnection, ZoteroLibrary } from '@/types/zotero'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ZoteroImportProgress from '@/components/import/ZoteroImportProgress.vue'

/**
 * 同步资料库弹窗：连接 Zotero 后在项目内选择要同步的文献库（个人/群组）与文件夹（分类），
 * 可同步整个文献库或勾选多个文件夹；同步会导入新增文献并刷新已导入文献的元数据与批注。
 */
const props = defineProps<{
  visible: boolean
  projectId: number
}>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  synced: []
}>()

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

/** 同步范围：整个文献库 / 勾选的文件夹（分类） */
const scopeMode = ref<'ALL' | 'COLLECTIONS'>('ALL')
const selectedCollectionKeys = ref<string[]>([])
const includeAnnotations = ref(true)
const allowDuplicates = ref(false)

const submitting = ref(false)
const activeJobId = ref<number | null>(null)
let jobCreated = false

const activeConnections = computed(() =>
  connections.value.filter((item) => item.status === 'ACTIVE'),
)
const activeConnection = computed(
  () => connections.value.find((item) => item.id === activeConnectionId.value) ?? null,
)
const activeLibrary = computed(
  () => libraries.value.find((lib) => libraryKeyOf(lib) === activeLibraryKey.value) ?? null,
)
const canSubmit = computed(
  () =>
    !submitting.value
    && activeConnection.value !== null
    && activeLibrary.value !== null
    && (scopeMode.value === 'ALL' || selectedCollectionKeys.value.length > 0),
)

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

function resetDialog(): void {
  connectionsError.value = ''
  librariesError.value = ''
  collectionsError.value = ''
  libraries.value = []
  activeLibraryKey.value = ''
  collections.value = []
  scopeMode.value = 'ALL'
  selectedCollectionKeys.value = []
  includeAnnotations.value = true
  allowDuplicates.value = false
  submitting.value = false
  activeJobId.value = null
  jobCreated = false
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
  selectedCollectionKeys.value = []
  scopeMode.value = 'ALL'
  try {
    const result = await fetchZoteroLibraries(connectionId)
    libraries.value = result.libraries
    if (result.libraries.length > 0) {
      activeLibraryKey.value = libraryKeyOf(result.libraries[0])
      await loadCollections()
    }
  } catch (err) {
    libraries.value = []
    librariesError.value = resolveError(err, '加载 Zotero 文献库失败')
  } finally {
    librariesLoading.value = false
  }
}

async function loadCollections(): Promise<void> {
  const connection = activeConnection.value
  const library = activeLibrary.value
  if (!connection || !library) {
    return
  }
  collectionsLoading.value = true
  collectionsError.value = ''
  selectedCollectionKeys.value = []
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

function handleConnectionChange(value: number): void {
  activeConnectionId.value = value
  void loadLibraries()
}

function handleLibraryChange(): void {
  void loadCollections()
}

function toggleCollection(key: string): void {
  const next = new Set(selectedCollectionKeys.value)
  if (next.has(key)) {
    next.delete(key)
  } else {
    next.add(key)
  }
  selectedCollectionKeys.value = Array.from(next)
}

function selectAllCollections(): void {
  selectedCollectionKeys.value = collections.value.map((item) => item.key)
}

function clearCollections(): void {
  selectedCollectionKeys.value = []
}

async function handleSubmit(): Promise<void> {
  const connection = activeConnection.value
  const library = activeLibrary.value
  if (!connection || !library || !canSubmit.value) {
    return
  }
  const useCollections = scopeMode.value === 'COLLECTIONS'
  submitting.value = true
  try {
    const result = await startZoteroImport(props.projectId, {
      integrationId: connection.id,
      libraryType: library.libraryType,
      libraryId: library.libraryId,
      scopeType: useCollections ? 'COLLECTIONS' : 'ALL',
      collectionKeys: useCollections ? selectedCollectionKeys.value : undefined,
      includeAnnotations: includeAnnotations.value,
      refreshMetadata: true,
      allowDuplicates: allowDuplicates.value,
    })
    activeJobId.value = result.jobId
    jobCreated = true
    ElMessage.success('同步任务已创建，正在后台导入所选资源')
  } catch (err) {
    ElMessage.error(resolveError(err, '创建同步任务失败，请稍后重试'))
  } finally {
    submitting.value = false
  }
}

function handleDialogClosed(): void {
  if (jobCreated) {
    emit('synced')
  }
  activeJobId.value = null
  jobCreated = false
}

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      resetDialog()
      void loadConnections()
    }
  },
)
</script>

<template>
  <el-dialog
    :model-value="visible"
    title="同步资料库"
    width="760px"
    top="6vh"
    append-to-body
    :close-on-click-modal="false"
    class="zotero-sync-dialog"
    @update:model-value="emit('update:visible', $event)"
    @closed="handleDialogClosed"
  >
    <div class="zotero-sync" data-feature="zotero.sync.dialog">
      <el-alert
        v-if="connectionsError"
        :title="connectionsError"
        type="error"
        :closable="false"
        show-icon
      />
      <LoadingSkeleton v-if="connectionsLoading" :rows="4" />

      <div v-else-if="activeConnections.length === 0" class="not-connected">
        <EmptyState
          title="尚未连接 Zotero 文献库"
          description="同步资料库前请先在安全设置中完成 Zotero 授权连接。"
        />
        <RouterLink to="/settings/security" @click="emit('update:visible', false)">
          <el-button type="primary" size="small" data-feature="zotero.sync.goto-connect">
            去连接 Zotero
          </el-button>
        </RouterLink>
      </div>

      <ZoteroImportProgress v-else-if="activeJobId" :job-id="activeJobId" />

      <template v-else>
        <p class="dialog-desc">
          选择要同步到本项目的 Zotero 文献库与文件夹：首次同步会导入所选范围内的文献、PDF 与批注，已导入的文献会刷新元数据与新增批注。
        </p>

        <div class="form-row">
          <span class="field-label">Zotero 账号</span>
          <el-select
            :model-value="activeConnectionId"
            size="small"
            class="field-select"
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

        <div class="form-row">
          <span class="field-label">文献库</span>
          <el-select
            v-model="activeLibraryKey"
            size="small"
            class="field-select"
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
        <el-alert
          v-if="librariesError"
          :title="librariesError"
          type="error"
          :closable="false"
          show-icon
        />

        <div class="form-row is-top">
          <span class="field-label">同步范围</span>
          <div class="scope-box">
            <el-radio-group v-model="scopeMode" size="small">
              <el-radio value="ALL">整个文献库</el-radio>
              <el-radio value="COLLECTIONS">选择文件夹（分类）</el-radio>
            </el-radio-group>

            <div v-if="scopeMode === 'COLLECTIONS'" class="collection-box">
              <div class="collection-head">
                <span class="collection-count">
                  已选 {{ selectedCollectionKeys.length }} / {{ collections.length }} 个文件夹
                </span>
                <div class="collection-actions">
                  <el-button
                    link
                    type="primary"
                    size="small"
                    :disabled="collections.length === 0"
                    @click="selectAllCollections"
                  >
                    全选
                  </el-button>
                  <el-button
                    link
                    size="small"
                    :disabled="selectedCollectionKeys.length === 0"
                    @click="clearCollections"
                  >
                    清空
                  </el-button>
                </div>
              </div>
              <el-alert
                v-if="collectionsError"
                :title="collectionsError"
                type="error"
                :closable="false"
                show-icon
                class="collection-alert"
              />
              <LoadingSkeleton v-else-if="collectionsLoading" :rows="3" />
              <p v-else-if="collections.length === 0" class="collection-empty">
                当前文献库没有文件夹，可选择「整个文献库」同步。
              </p>
              <ul v-else class="collection-list">
                <li v-for="row in collectionRows" :key="row.collection.key">
                  <el-checkbox
                    :model-value="selectedCollectionKeys.includes(row.collection.key)"
                    :style="{ paddingLeft: `${row.depth * 18}px` }"
                    class="collection-item"
                    @change="toggleCollection(row.collection.key)"
                  >
                    <span class="collection-name" :title="row.collection.name">
                      {{ row.collection.name }}
                    </span>
                  </el-checkbox>
                </li>
              </ul>
            </div>
          </div>
        </div>

        <div class="form-row is-top">
          <span class="field-label">同步选项</span>
          <div class="option-box">
            <el-checkbox v-model="includeAnnotations" data-feature="zotero.sync.annotations">
              同步批注
            </el-checkbox>
            <el-checkbox v-model="allowDuplicates" data-feature="zotero.sync.allow-duplicates">
              允许疑似重复文献导入
            </el-checkbox>
          </div>
        </div>
      </template>
    </div>

    <template #footer>
      <el-button @click="emit('update:visible', false)">
        {{ activeJobId ? '关闭' : '取消' }}
      </el-button>
      <el-button
        v-if="!connectionsLoading && activeConnections.length > 0 && !activeJobId"
        type="primary"
        :loading="submitting"
        :disabled="!canSubmit"
        data-feature="zotero.sync.start"
        @click="handleSubmit"
      >
        开始同步
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.zotero-sync {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.not-connected {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-4) 0;
}

.dialog-desc {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.form-row {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.form-row.is-top {
  align-items: flex-start;
}

.field-label {
  flex: none;
  width: 72px;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.field-select {
  width: 320px;
}

.scope-box,
.option-box {
  flex: 1;
  min-width: 0;
}

.scope-box {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.option-box {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
}

.collection-box {
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.collection-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.collection-count {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.collection-alert {
  margin-top: var(--space-2);
}

.collection-empty {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.collection-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  max-height: 240px;
  padding: 0;
  margin: var(--space-2) 0 0;
  overflow-y: auto;
  list-style: none;
}

.collection-item {
  width: 100%;
  height: 28px;
  margin-right: 0;
}

.collection-name {
  display: inline-block;
  max-width: 460px;
  overflow: hidden;
  font-size: var(--font-size-sm);
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: middle;
}
</style>
