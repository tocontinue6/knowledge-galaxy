<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { UploadFile, UploadUserFile } from 'element-plus'
import { uploadProjectFile } from '@/api/file'
import { isApiError } from '@/request/error'
import type { FileUploadResult, Folder } from '@/types/file'
import { formatFileSize } from '@/utils/format'
import { buildFolderTreeWithRoot, ROOT_FOLDER_ID, ROOT_FOLDER_NAME } from '@/utils/folder'
import type { FolderTreeNode } from '@/utils/folder'

const MAX_SIZE_BYTES = 50 * 1024 * 1024
const MAX_FILES = 10
const SUPPORTED_EXTENSIONS = ['.pdf', '.docx']

interface Props {
  visible: boolean
  projectId: number
  folders: Folder[]
  /** 打开弹窗时默认选中的目标目录 */
  defaultFolderId: number
  /** 根目录展示名称，项目文献页传入项目名称 */
  rootName?: string
}

const props = withDefaults(defineProps<Props>(), {
  rootName: ROOT_FOLDER_NAME,
})

const emit = defineEmits<{
  'update:visible': [value: boolean]
  uploaded: [result: FileUploadResult]
}>()

const selectedFolderId = ref(0)
const fileList = ref<UploadUserFile[]>([])
const validationError = ref('')
const uploading = ref(false)
const percent = ref(0)

const treeData = computed<FolderTreeNode[]>(() =>
  buildFolderTreeWithRoot(props.folders, props.rootName),
)
const pendingFiles = computed<File[]>(() =>
  fileList.value.flatMap((item) => (item.raw ? [item.raw] : [])),
)
const canSubmit = computed(
  () => !uploading.value && pendingFiles.value.length > 0 && !validationError.value,
)

// 每次打开重置为默认目录与空文件，避免上次状态残留
watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      selectedFolderId.value = props.defaultFolderId || ROOT_FOLDER_ID
      resetFile()
    }
  },
)

function resetFile(): void {
  fileList.value = []
  validationError.value = ''
  percent.value = 0
}

/** 选择文件后逐个校验，非法文件直接从列表移除并提示 */
function handleChange(uploadFile: UploadFile, uploadFiles: UploadUserFile[]): void {
  validationError.value = ''
  const raw = uploadFile.raw
  if (!raw) {
    return
  }
  if (!SUPPORTED_EXTENSIONS.some((ext) => raw.name.toLowerCase().endsWith(ext))) {
    validationError.value = `「${raw.name}」不是支持的格式（PDF / DOCX），已移除`
    removeByUid(uploadFile.uid)
    return
  }
  if (raw.size > MAX_SIZE_BYTES) {
    validationError.value = `「${raw.name}」大小 ${formatFileSize(raw.size)} 超过 50MB 限制，已移除`
    removeByUid(uploadFile.uid)
    return
  }
  if (uploadFiles.length > MAX_FILES) {
    validationError.value = `一次最多上传 ${MAX_FILES} 个文件`
    removeByUid(uploadFile.uid)
  }
}

function removeByUid(uid: number): void {
  fileList.value = fileList.value.filter((item) => item.uid !== uid)
}

function handleRemove(): void {
  validationError.value = ''
}

/** 超出数量限制时给出明确提示 */
function handleExceed(): void {
  ElMessage.warning(`一次最多上传 ${MAX_FILES} 个文件，请先移除部分已选文件`)
}

function close(): void {
  if (uploading.value) {
    return
  }
  emit('update:visible', false)
}

async function handleSubmit(): Promise<void> {
  const files = pendingFiles.value
  if (files.length === 0) {
    validationError.value = '请选择要上传的 PDF 或 DOCX 文件'
    return
  }
  if (validationError.value) {
    return
  }

  uploading.value = true
  percent.value = 0
  let success = 0
  let duplicated = 0
  let failed = 0
  try {
    for (let index = 0; index < files.length; index += 1) {
      const file = files[index]
      try {
        const result = await uploadProjectFile(
          props.projectId,
          file,
          selectedFolderId.value,
          (value) => {
            percent.value = Math.round(((index + value / 100) / files.length) * 100)
          },
        )
        if (result.duplicated) {
          duplicated += 1
        } else {
          success += 1
        }
        emit('uploaded', result)
      } catch (error) {
        failed += 1
        ElMessage.warning(
          `「${file.name}」上传失败：${isApiError(error) && error.message ? error.message : '请稍后重试'}`,
        )
      }
    }
    percent.value = 100
    ElMessage.success(
      `批量上传完成：成功 ${success} 个，复用 ${duplicated} 个${failed > 0 ? `，失败 ${failed} 个` : ''}`,
    )
    if (failed === 0) {
      emit('update:visible', false)
    } else {
      resetFile()
    }
  } finally {
    uploading.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    title="上传文献"
    width="520px"    :close-on-click-modal="false"
    :close-on-press-escape="!uploading"
    :show-close="!uploading"
    @update:model-value="emit('update:visible', $event)"
  >
    <div class="upload-folder">
      <span class="field-label">目标目录</span>
      <el-tree-select
        v-model="selectedFolderId"
        :data="treeData"
        node-key="id"
        :props="{ label: 'name', children: 'children' }"
        check-strictly
        default-expand-all
        class="folder-select"
      />
    </div>

    <el-upload
      v-model:file-list="fileList"
      drag
      multiple
      accept=".pdf,.docx"
      :auto-upload="false"
      :limit="MAX_FILES"
      :on-change="handleChange"
      :on-remove="handleRemove"
      :on-exceed="handleExceed"
    >
      <div class="upload-hint">将 PDF / DOCX 文件拖到此处，或点击选择文件（支持多选）</div>
      <template #tip>
        <div class="upload-tip">仅支持 PDF 与 DOCX 格式，单个文件不超过 50MB，一次最多 10 个</div>
      </template>
    </el-upload>

    <p v-if="validationError" class="upload-error">{{ validationError }}</p>
    <el-progress v-if="uploading" :percentage="percent" class="upload-progress" />

    <template #footer>
      <el-button :disabled="uploading" @click="close">取消</el-button>
      <el-button type="primary" :loading="uploading" :disabled="!canSubmit" @click="handleSubmit">
        {{ pendingFiles.length ? `上传 ${pendingFiles.length} 个文件` : '开始上传' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.upload-folder {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.field-label {
  flex: none;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.folder-select {
  flex: 1;
}

.upload-hint {
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.upload-tip {
  margin-top: var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.upload-error {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-danger);
}

.upload-progress {
  margin-top: var(--space-3);
}
</style>
