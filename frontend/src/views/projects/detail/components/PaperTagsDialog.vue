<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { updateProjectPaper } from '@/api/paper'
import { isApiError } from '@/request/error'
import type { ProjectPaperItem } from '@/types/paper'

interface Props {
  /** 弹窗可见性，由父组件通过 v-model:visible 控制 */
  visible: boolean
  projectId: number
  /** 待设置标签的文献，null 时不提交 */
  paper: ProjectPaperItem | null
}

const props = defineProps<Props>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  /** 保存成功，父组件据此刷新列表 */
  saved: []
}>()

/** 与后端 @Size(max = 20) 校验保持一致 */
const MAX_TAGS = 20

const tags = ref<string[]>([])
const submitting = ref(false)
const errorMessage = ref('')

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

watch(
  () => props.visible,
  (visible) => {
    if (!visible) {
      return
    }
    tags.value = props.paper ? [...props.paper.tags] : []
    errorMessage.value = ''
  },
)

async function handleSubmit(): Promise<void> {
  const paper = props.paper
  if (!paper || submitting.value) {
    return
  }
  submitting.value = true
  errorMessage.value = ''
  try {
    await updateProjectPaper(props.projectId, paper.paperId, { tags: tags.value })
    ElMessage.success('标签已更新')
    emit('saved')
    dialogVisible.value = false
  } catch (error) {
    errorMessage.value = isApiError(error) ? error.message : '保存失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog v-model="dialogVisible" title="设置标签" width="480px" :close-on-click-modal="false">
    <el-alert
      v-if="errorMessage"
      class="form-alert"
      :title="errorMessage"
      type="error"
      :closable="false"
      show-icon
    />
    <p class="dialog-desc">标签只对当前项目生效，最多 20 个；输入后按回车添加。</p>
    <el-select
      v-model="tags"
      class="tag-select"
      multiple
      filterable
      allow-create
      default-first-option
      :multiple-limit="MAX_TAGS"
      placeholder="输入标签后按回车"
    />
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.form-alert {
  margin-bottom: var(--space-4);
}

.dialog-desc {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.tag-select {
  width: 100%;
}
</style>
