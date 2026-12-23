<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { importPaperByIdentifiers } from '@/api/literature-extra'
import { isApiError } from '@/request/error'
import type { IdentifierImportResult } from '@/types/literature-extra'

/**
 * 按标识符添加文献弹窗：支持一次输入多个标识符（每行一个），
 * 自动识别 DOI、PMID、arXiv ID、ISBN 或 ADS 条码，导入到当前项目文件夹。
 */
const props = defineProps<{
  visible: boolean
  projectId: number
  folderId: number
  folderName: string
}>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  imported: [result: IdentifierImportResult]
}>()

const router = useRouter()
const inputText = ref('')
const submitting = ref(false)
const errorMessage = ref('')
const result = ref<IdentifierImportResult | null>(null)

const identifiers = computed(() =>
  inputText.value
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line.length > 0),
)

const statusLabels: Record<string, string> = {
  SUCCESS: '已导入',
  DUPLICATE: '已存在',
  FAILED: '失败',
}

function statusTagType(status: string): 'success' | 'warning' | 'danger' {
  if (status === 'SUCCESS') {
    return 'success'
  }
  return status === 'DUPLICATE' ? 'warning' : 'danger'
}

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      inputText.value = ''
      errorMessage.value = ''
      result.value = null
    }
  },
)

function close(): void {
  if (submitting.value) {
    return
  }
  emit('update:visible', false)
}

function continueImport(): void {
  result.value = null
  errorMessage.value = ''
  inputText.value = ''
}

function openPaper(paperId: number | null): void {
  if (!paperId) {
    return
  }
  emit('update:visible', false)
  void router.push({ name: 'literature-detail', params: { paperId } })
}

async function handleSubmit(): Promise<void> {
  if (identifiers.value.length === 0) {
    errorMessage.value = '请至少输入一个标识符（每行一个）'
    return
  }
  if (identifiers.value.length > 50) {
    errorMessage.value = '一次最多导入 50 个标识符'
    return
  }
  if (submitting.value) {
    return
  }
  submitting.value = true
  errorMessage.value = ''
  try {
    const imported = await importPaperByIdentifiers(props.projectId, {
      identifiers: identifiers.value,
      folderId: props.folderId,
    })
    result.value = imported
    if (imported.successCount > 0) {
      ElMessage.success(`导入完成：成功 ${imported.successCount} 篇`)
    } else if (imported.duplicateCount > 0) {
      ElMessage.warning('输入的文献均已存在于当前项目')
    } else {
      ElMessage.warning('没有成功导入的文献，请查看逐条结果')
    }
    emit('imported', imported)
  } catch (error) {
    errorMessage.value =
      isApiError(error) && error.message ? error.message : '标识符导入失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    title="按标识符添加文献"
    width="680px"
    :close-on-click-modal="false"
    :close-on-press-escape="!submitting"
    :show-close="!submitting"
    @update:model-value="emit('update:visible', $event)"
  >
    <template v-if="!result">
      <p class="dialog-desc">
        输入 ISBN、DOI、PMID、arXiv ID 或 ADS 条码来添加文献，每行一个；自动检索元数据并尝试下载开放获取 PDF。
      </p>
      <p class="folder-line">导入到当前文件夹：<strong>{{ folderName }}</strong></p>
      <el-alert
        v-if="errorMessage"
        :title="errorMessage"
        type="error"
        :closable="false"
        show-icon
        class="dialog-alert"
      />
      <el-input
        v-model="inputText"
        type="textarea"
        :rows="6"
        :disabled="submitting"
        placeholder="每行一个标识符，例如：&#10;10.1038/s41586-020-2649-2&#10;PMID: 32269372&#10;arXiv: 1706.03762&#10;ISBN: 9787111544937&#10;2020ApJ...900L...1A"
        data-feature="identifier.import.input"
      />
      <p class="dialog-hint">
        已识别 {{ identifiers.length }} 个标识符；支持直接粘贴 doi.org 链接；同 DOI 或同标题文献已存在时会提示重复。
      </p>
    </template>

    <template v-else>
      <div class="result-summary">
        <el-tag type="success" size="small">成功 {{ result.successCount }}</el-tag>
        <el-tag type="warning" size="small">已存在 {{ result.duplicateCount }}</el-tag>
        <el-tag type="danger" size="small">失败 {{ result.failedCount }}</el-tag>
      </div>
      <ul class="result-list">
        <li v-for="(item, index) in result.results" :key="index" class="result-item">
          <div class="result-head">
            <span class="result-input" :title="item.input">{{ item.input }}</span>
            <el-tag size="small" :type="statusTagType(item.status)">
              {{ statusLabels[item.status] ?? item.status }}
            </el-tag>
            <el-tag v-if="item.identifierType" size="small" type="info">
              {{ item.identifierType }}
            </el-tag>
          </div>
          <p v-if="item.title" class="result-title">{{ item.title }}</p>
          <p class="result-meta">
            <template v-if="item.authors?.length">{{ item.authors.slice(0, 3).join('、') }} · </template>
            <template v-if="item.publicationYear">{{ item.publicationYear }} · </template>
            <template v-if="item.journal">{{ item.journal }}</template>
          </p>
          <p v-if="item.message" class="result-message">{{ item.message }}</p>
          <div class="result-actions">
            <el-button
              v-if="item.paperId"
              link
              type="primary"
              size="small"
              @click="openPaper(item.paperId)"
            >
              查看文献
            </el-button>
            <el-button
              v-if="item.duplicatePaperId"
              link
              type="primary"
              size="small"
              @click="openPaper(item.duplicatePaperId)"
            >
              打开已有文献
            </el-button>
          </div>
        </li>
      </ul>
    </template>

    <template #footer>
      <template v-if="result">
        <el-button @click="continueImport">继续导入</el-button>
        <el-button type="primary" @click="close">完成</el-button>
      </template>
      <template v-else>
        <el-button :disabled="submitting" @click="close">取消</el-button>
        <el-button
          type="primary"
          :loading="submitting"
          data-feature="identifier.import.submit"
          @click="handleSubmit"
        >
          {{ submitting ? '检索导入中' : `开始导入${identifiers.length ? `（${identifiers.length}）` : ''}` }}
        </el-button>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.dialog-desc {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.folder-line {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.dialog-alert {
  margin-bottom: var(--space-3);
}

.dialog-hint {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.result-summary {
  display: flex;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.result-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  max-height: 420px;
  padding: 0;
  margin: 0;
  overflow-y: auto;
  list-style: none;
}

.result-item {
  padding: var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.result-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.result-input {
  max-width: 340px;
  overflow: hidden;
  font-family: var(--font-family-mono, monospace);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.result-title {
  margin: 6px 0 0;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.result-meta {
  margin: 4px 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.result-message {
  margin: 4px 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.result-actions {
  display: flex;
  gap: var(--space-2);
  margin-top: 4px;
}
</style>
