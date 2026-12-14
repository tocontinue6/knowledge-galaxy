<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { Folder } from '@/types/file'
import { buildFolderTreeWithRoot, ROOT_FOLDER_ID, ROOT_FOLDER_NAME } from '@/utils/folder'
import type { FolderTreeNode } from '@/utils/folder'

interface Props {
  visible: boolean
  title: string
  folders: Folder[]
  /** 禁止选择的目录（自身及其子孙），避免把目录移动到自己的子树下 */
  excludeIds?: number[]
  /** 当前所在目录，作为选择框默认值 */
  currentId?: number
  /** 根目录展示名称，项目文献页传入项目名称 */
  rootName?: string
}

const props = withDefaults(defineProps<Props>(), {
  excludeIds: () => [],
  currentId: ROOT_FOLDER_ID,
  rootName: ROOT_FOLDER_NAME,
})

const emit = defineEmits<{
  'update:visible': [value: boolean]
  confirm: [folderId: number]
}>()

const selectedId = ref<number>(ROOT_FOLDER_ID)

/** 过滤掉不可选目录后仍保持树结构，被排除目录的子树一并过滤 */
const treeData = computed<FolderTreeNode[]>(() => {
  const excluded = new Set(props.excludeIds)
  const filterNodes = (nodes: FolderTreeNode[]): FolderTreeNode[] =>
    nodes
      .filter((node) => !excluded.has(node.id))
      .map((node) => ({ ...node, children: filterNodes(node.children) }))
  return filterNodes(buildFolderTreeWithRoot(props.folders, props.rootName))
})

// 每次打开都回到当前所在目录，避免沿上次选择的残留值
watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      selectedId.value = props.currentId
    }
  },
)

function close(): void {
  emit('update:visible', false)
}

function handleConfirm(): void {
  emit('confirm', selectedId.value)
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    :title="title"
    width="420px"
    @update:model-value="emit('update:visible', $event)"
  >
    <el-tree-select
      v-model="selectedId"
      :data="treeData"
      node-key="id"
      :props="{ label: 'name', children: 'children' }"
      check-strictly
      default-expand-all
      class="folder-select"
    />
    <template #footer>
      <el-button @click="close">取消</el-button>
      <el-button type="primary" @click="handleConfirm">确定</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.folder-select {
  width: 100%;
}
</style>
