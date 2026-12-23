<script setup lang="ts">
import ZoteroImportPanel from '@/components/import/ZoteroImportPanel.vue'

/**
 * 从 Zotero 导入弹窗：复用 ZoteroImportPanel 的授权连接、文献库/文件夹（分类）选择与导入进度。
 * 关闭后通知项目文献页刷新列表。
 */
defineProps<{
  visible: boolean
  projectId: number
}>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  closed: []
}>()
</script>

<template>
  <el-dialog
    :model-value="visible"
    title="从 Zotero 导入"
    width="980px"
    top="5vh"
    append-to-body
    class="zotero-import-dialog"
    @update:model-value="emit('update:visible', $event)"
    @closed="emit('closed')"
  >
    <p class="dialog-desc">
      选择已授权的 Zotero 连接与文献库，按文件夹（分类）导入整个文件夹或勾选文献；未连接时请先前往安全设置完成 Zotero 授权。
    </p>
    <ZoteroImportPanel :project-id="projectId" />
  </el-dialog>
</template>

<style scoped>
.dialog-desc {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}
</style>
