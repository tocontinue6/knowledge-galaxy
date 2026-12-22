<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox, ElTree } from 'element-plus'
import { createFolder, removeFolder, updateFolder } from '@/api/folder'
import { isApiError } from '@/request/error'
import type { Folder } from '@/types/file'
import { buildFolderTreeWithRoot, collectFolderIds, ROOT_FOLDER_ID, ROOT_FOLDER_NAME } from '@/utils/folder'
import type { FolderTreeNode } from '@/utils/folder'
import FolderPickerDialog from './FolderPickerDialog.vue'

interface Props {
  projectId: number
  folders: Folder[]
  /** 当前选中的目录 id，0 表示根目录 */
  selectedId: number
  /** 根目录展示名称，默认“根目录”，项目文献页传入项目名称 */
  rootName?: string
}

const props = withDefaults(defineProps<Props>(), {
  rootName: ROOT_FOLDER_NAME,
})

const emit = defineEmits<{
  'update:selectedId': [value: number]
  /** 目录结构发生变化，父组件需要重新拉取文件列表 */
  changed: []
}>()

const moveVisible = ref(false)
const movingFolder = ref<Folder | null>(null)
const treeRef = ref<InstanceType<typeof ElTree>>()

const treeData = computed<FolderTreeNode[]>(() => buildFolderTreeWithRoot(props.folders, props.rootName))
const selectedFolder = computed<Folder | null>(
  () => props.folders.find((folder) => folder.id === props.selectedId) ?? null,
)
/** 根目录不支持重命名、移动与删除 */
const rootSelected = computed(() => props.selectedId === ROOT_FOLDER_ID)
const excludeIds = computed<number[]>(() =>
  movingFolder.value ? collectFolderIds(props.folders, movingFolder.value.id) : [],
)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

// 选中项可能由父组件改动（新建后自动选中、删除后回退父目录），需同步树的高亮
watch(
  () => props.selectedId,
  (value) => {
    treeRef.value?.setCurrentKey(value)
  },
)

/** 树节点点击即切换目录，根节点 id=0 对应项目根目录 */
function handleNodeClick(node: { id?: number }): void {
  if (typeof node.id === 'number') {
    emit('update:selectedId', node.id)
  }
}

function selectFolder(folderId: number): void {
  emit('update:selectedId', folderId)
  emit('changed')
}

function validateName(value: string): boolean | string {
  return value.trim().length > 0 || '文件夹名称不能为空'
}

/** 在当前选中目录下新建子目录 */
async function handleCreate(): Promise<void> {
  let name = ''
  try {
    const result = await ElMessageBox.prompt('请输入文件夹名称', '新建文件夹', {
      inputValidator: validateName,
      confirmButtonText: '创建',
      cancelButtonText: '取消',
    })
    name = result.value.trim()
  } catch {
    return
  }

  try {
    const folder = await createFolder(props.projectId, {
      name,
      parentId: props.selectedId,
    })
    ElMessage.success('文件夹已创建')
    selectFolder(folder.id)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '创建文件夹失败，请稍后重试'))
  }
}

async function handleRename(): Promise<void> {
  const folder = selectedFolder.value
  if (!folder) {
    return
  }
  let name = ''
  try {
    const result = await ElMessageBox.prompt('请输入新的文件夹名称', '重命名文件夹', {
      inputValue: folder.name,
      inputValidator: validateName,
      confirmButtonText: '保存',
      cancelButtonText: '取消',
    })
    name = result.value.trim()
  } catch {
    return
  }

  try {
    await updateFolder(folder.id, {
      name,
      parentId: folder.parentId,
      sortOrder: folder.sortOrder,
    })
    ElMessage.success('文件夹已重命名')
    emit('changed')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '重命名失败，请稍后重试'))
  }
}

async function handleDelete(): Promise<void> {
  const folder = selectedFolder.value
  if (!folder) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `删除文件夹「${folder.name}」后不可恢复。目录非空时将无法删除，请先移动或删除其中内容。`,
      '删除文件夹',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }

  try {
    await removeFolder(folder.id)
    ElMessage.success('文件夹已删除')
    selectFolder(folder.parentId)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除失败，请稍后重试'))
  }
}

function openMove(): void {
  const folder = selectedFolder.value
  if (!folder) {
    return
  }
  movingFolder.value = folder
  moveVisible.value = true
}

/** 移动目录只改 parentId，名称与排序保持不变 */
async function handleMoveConfirm(parentId: number): Promise<void> {
  const folder = movingFolder.value
  if (!folder) {
    return
  }
  try {
    await updateFolder(folder.id, {
      name: folder.name,
      parentId,
      sortOrder: folder.sortOrder,
    })
    ElMessage.success('文件夹已移动')
    moveVisible.value = false
    emit('changed')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '移动失败，请稍后重试'))
  }
}
</script>

<template>
  <div class="folder-panel">
    <div class="panel-header">
      <span class="panel-title">文件夹</span>
      <el-button link type="primary" @click="handleCreate">新建</el-button>
    </div>

    <el-tree
      ref="treeRef"
      :data="treeData"
      node-key="id"
      :props="{ label: 'name', children: 'children' }"
      :current-node-key="selectedId"
      highlight-current
      default-expand-all
      :expand-on-click-node="false"
      class="folder-tree"
      @node-click="handleNodeClick"
    >
      <template #default="{ data }">
        <span class="folder-node-label" :title="data.name">{{ data.name }}</span>
      </template>
    </el-tree>

    <div class="panel-actions">
      <el-button size="small" :disabled="rootSelected" @click="handleRename">重命名</el-button>
      <el-button size="small" :disabled="rootSelected" @click="openMove">移动到</el-button>
      <el-button size="small" type="danger" plain :disabled="rootSelected" @click="handleDelete">
        删除
      </el-button>
    </div>
    <p class="panel-hint">新建的目录会挂在当前选中目录下，仅空目录可删除。</p>

    <FolderPickerDialog
      v-model:visible="moveVisible"
      title="移动文件夹"
      :folders="folders"
      :root-name="rootName"
      :exclude-ids="excludeIds"
      :current-id="movingFolder?.parentId ?? ROOT_FOLDER_ID"
      @confirm="handleMoveConfirm"
    />
  </div>
</template>

<style scoped>
.folder-panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-height: 420px;
}

.panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.panel-title {
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.folder-tree {
  flex: 1;
  overflow: auto;
  background-color: transparent;
}

.folder-node-label {
  display: inline-block;
  max-width: 190px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: middle;
}

.panel-actions {
  display: flex;
  gap: var(--space-2);
}

.panel-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}
</style>
