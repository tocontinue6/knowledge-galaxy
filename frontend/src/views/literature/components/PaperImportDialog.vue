<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { importPaperToProject } from '@/api/literature-extra'
import { isApiError, ResultCode } from '@/request/error'
import type { PaperDuplicateInfo } from '@/types/literature-extra'

interface Props {
  /** 弹窗可见性，由父组件通过 v-model:visible 控制 */
  visible: boolean
  /** 导入目标项目，必填；未选择项目时不允许提交 */
  projectId: number | null
}

const props = defineProps<Props>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  /** 导入成功，父组件据此刷新文献列表 */
  imported: []
}>()

const router = useRouter()

const title = ref('')
const doi = ref('')
const url = ref('')
const journal = ref('')
const publicationYear = ref<number | undefined>(undefined)
const authors = ref<string[]>([])

const submitting = ref(false)
const errorMessage = ref('')
const duplicate = ref<PaperDuplicateInfo | null>(null)

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

/** 后端 40900 的 data 形状：{ duplicatePaperId, duplicateTitle } */
function parseDuplicate(data: unknown): PaperDuplicateInfo | null {
  if (typeof data !== 'object' || data === null) {
    return null
  }
  const candidate = data as Partial<PaperDuplicateInfo>
  if (typeof candidate.duplicatePaperId !== 'number') {
    return null
  }
  return {
    duplicatePaperId: candidate.duplicatePaperId,
    duplicateTitle: typeof candidate.duplicateTitle === 'string' ? candidate.duplicateTitle : null,
  }
}

function resetForm(): void {
  title.value = ''
  doi.value = ''
  url.value = ''
  journal.value = ''
  publicationYear.value = undefined
  authors.value = []
  errorMessage.value = ''
  duplicate.value = null
}

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      resetForm()
    }
  },
)

async function handleSubmit(): Promise<void> {
  if (submitting.value) {
    return
  }
  if (!props.projectId) {
    errorMessage.value = '请先选择目标项目'
    return
  }
  const paperTitle = title.value.trim()
  const paperDoi = doi.value.trim()
  const paperUrl = url.value.trim()
  if (!paperTitle && !paperDoi && !paperUrl) {
    errorMessage.value = '请至少填写标题、DOI 或文献链接'
    return
  }
  submitting.value = true
  errorMessage.value = ''
  duplicate.value = null
  try {
    const result = await importPaperToProject(props.projectId, {
      title: paperTitle || null,
      doi: paperDoi || null,
      url: paperUrl || null,
      journal: journal.value.trim() || null,
      publicationYear: publicationYear.value ?? null,
      authors: authors.value.map((author) => author.trim()).filter(Boolean),
    })
    ElMessage.success(`已导入文献：${result.title}`)
    emit('imported')
    dialogVisible.value = false
  } catch (error) {
    if (isApiError(error) && error.code === ResultCode.STATE_CONFLICT) {
      duplicate.value = parseDuplicate(error.data)
      errorMessage.value = error.message || '该项目已存在相同 DOI 或标题的文献'
      return
    }
    errorMessage.value = isApiError(error) ? error.message : '导入失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}

/** 跳转到已存在的重复文献详情，便于用户核对 */
function openDuplicate(): void {
  const paperId = duplicate.value?.duplicatePaperId
  if (!paperId) {
    return
  }
  dialogVisible.value = false
  void router.push(`/literature/${paperId}`)
}
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    title="导入文献"
    width="620px"
    :close-on-click-modal="false"
  >
    <el-alert
      v-if="errorMessage"
      class="form-alert"
      :title="errorMessage"
      type="error"
      :closable="false"
      show-icon
    >
      <template v-if="duplicate?.duplicatePaperId" #default>
        <div class="duplicate-actions">
          <span v-if="duplicate.duplicateTitle">已存在：{{ duplicate.duplicateTitle }}</span>
          <el-button link type="primary" @click="openDuplicate">查看重复文献</el-button>
        </div>
      </template>
    </el-alert>

    <p class="dialog-desc">
      填写 DOI 或 doi.org 链接可自动识别 DOI；也可以直接手工录入元数据。导入后文献进入待解析状态。
    </p>

    <el-form label-position="top">
      <el-row :gutter="16">
        <el-col :span="12">
          <el-form-item label="DOI">
            <el-input v-model="doi" maxlength="255" placeholder="例如：10.1000/xyz123" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="文献链接">
            <el-input v-model="url" maxlength="1000" placeholder="https://doi.org/10.1000/xyz123" />
          </el-form-item>
        </el-col>
      </el-row>

      <el-form-item label="标题">
        <el-input v-model="title" maxlength="500" placeholder="文献标题，留空时以 DOI 兜底" />
      </el-form-item>

      <el-form-item label="作者">
        <el-select
          v-model="authors"
          class="full-width"
          multiple
          filterable
          allow-create
          default-first-option
          :multiple-limit="50"
          placeholder="输入作者姓名后按回车"
        />
      </el-form-item>

      <el-row :gutter="16">
        <el-col :span="8">
          <el-form-item label="发表年份">
            <el-input-number
              v-model="publicationYear"
              class="full-width"
              :min="1000"
              :max="2100"
              controls-position="right"
            />
          </el-form-item>
        </el-col>
        <el-col :span="16">
          <el-form-item label="期刊 / 会议">
            <el-input v-model="journal" maxlength="255" placeholder="期刊或会议名称" />
          </el-form-item>
        </el-col>
      </el-row>
    </el-form>

    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">导入</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.form-alert {
  margin-bottom: var(--space-4);
}

.dialog-desc {
  margin: 0 0 var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.duplicate-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-1);
  font-size: var(--font-size-sm);
}

.full-width {
  width: 100%;
}
</style>
