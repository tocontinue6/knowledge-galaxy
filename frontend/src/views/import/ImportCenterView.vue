<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { UploadFile } from 'element-plus'
import { importBatch } from '@/api/import'
import type { BatchImportResult, BatchImportType } from '@/api/import'
import { isApiError } from '@/request/error'
import ZoteroImportPanel from '@/components/import/ZoteroImportPanel.vue'

const route = useRoute()

type ImportFormat = 'CSV' | 'JSON'

const TYPE_OPTIONS: Array<{ value: BatchImportType; label: string; hint: string }> = [
  {
    value: 'PAPER',
    label: '论文元数据',
    hint: '导入后进入项目文献库，标题必填；DOI 或标题重复的行会被跳过',
  },
  {
    value: 'REFERENCE',
    label: '参考文献',
    hint: '按参考文献条目导入为项目文献，标记来源为批量参考文献',
  },
]

const TEMPLATES: Record<BatchImportType, Record<ImportFormat, string>> = {
  PAPER: {
    CSV: 'title,authors,doi,journal,year,abstract\n基于图神经网络的文献推荐,张三;李四,10.1000/xyz123,计算机学报,2024,本文提出一种文献推荐方法。',
    JSON: '[\n  {\n    "title": "基于图神经网络的文献推荐",\n    "authors": "张三;李四",\n    "doi": "10.1000/xyz123",\n    "journal": "计算机学报",\n    "year": 2024,\n    "abstract": "本文提出一种文献推荐方法。"\n  }\n]',
  },
  REFERENCE: {
    CSV: 'title,authors,journal,year,doi\nAttention Is All You Need,Vaswani et al.,NeurIPS,2017,10.5555/3295222',
    JSON: '[\n  {\n    "title": "Attention Is All You Need",\n    "authors": "Vaswani et al.",\n    "journal": "NeurIPS",\n    "year": 2017,\n    "doi": "10.5555/3295222"\n  }\n]',
  },
}

const projectId = computed(() => Number(route.params.id ?? 0))

/** 导入方式：批量导入（CSV/JSON）或从 Zotero 导入 */
const activeTab = ref<'BATCH' | 'ZOTERO'>('BATCH')

const type = ref<BatchImportType>('PAPER')
const format = ref<ImportFormat>('CSV')
const content = ref('')
const submitting = ref(false)
const result = ref<BatchImportResult | null>(null)

const currentHint = computed(
  () => TYPE_OPTIONS.find((option) => option.value === type.value)?.hint ?? '',
)

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function statusTagType(status: string): 'success' | 'warning' | 'danger' {
  if (status === 'SUCCESS') {
    return 'success'
  }
  return status === 'DUPLICATE' ? 'warning' : 'danger'
}

function statusLabel(status: string): string {
  if (status === 'SUCCESS') {
    return '成功'
  }
  return status === 'DUPLICATE' ? '重复' : '校验失败'
}

function fillTemplate(): void {
  content.value = TEMPLATES[type.value][format.value]
}

/** 读取本地文件为文本，大小限制与后端一致（2MB） */
async function handleFileChange(file: UploadFile): Promise<void> {
  const raw = file.raw
  if (!raw) {
    return
  }
  if (raw.size > 2 * 1024 * 1024) {
    ElMessage.warning('文件不能超过 2MB')
    return
  }
  content.value = await raw.text()
  format.value = raw.name.toLowerCase().endsWith('.json') ? 'JSON' : 'CSV'
}

async function handleSubmit(): Promise<void> {
  if (!projectId.value) {
    ElMessage.warning('项目参数缺失，请从项目工作台进入批量导入')
    return
  }
  if (!content.value.trim()) {
    ElMessage.warning('请粘贴导入内容或选择本地文件')
    return
  }
  if (submitting.value) {
    return
  }
  submitting.value = true
  try {
    result.value = await importBatch({
      type: type.value,
      format: format.value,
      projectId: projectId.value,
      content: content.value,
    })
    if (result.value.success > 0) {
      ElMessage.success(`导入完成：成功 ${result.value.success} 行`)
    } else {
      ElMessage.warning('没有成功导入的行，请查看逐行回执')
    }
  } catch (error) {
    result.value = null
    ElMessage.error(messageOf(error, '批量导入失败，请稍后重试'))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <section class="import-page">
    <header class="page-header">
      <h2 class="page-title">导入文献</h2>
      <p class="page-desc">
        支持论文元数据与参考文献的 CSV / JSON 批量导入，也可从已连接的 Zotero 文献库浏览并选择论文导入当前项目。
      </p>
    </header>

    <div class="import-tabs" data-feature="import.tabs">
      <button
        type="button"
        class="import-tab"
        :class="{ 'is-active': activeTab === 'BATCH' }"
        data-feature="import.tab.batch"
        @click="activeTab = 'BATCH'"
      >
        批量导入
      </button>
      <button
        type="button"
        class="import-tab"
        :class="{ 'is-active': activeTab === 'ZOTERO' }"
        data-feature="import.tab.zotero"
        @click="activeTab = 'ZOTERO'"
      >
        从 Zotero 导入
      </button>
    </div>

    <template v-if="activeTab === 'BATCH'">
    <div class="toolbar">
      <span class="project-label">项目 #{{ projectId }}</span>
      <span class="limit-hint">单次最多 500 行 · 内容不超过 2MB</span>
    </div>

    <el-card shadow="never" class="import-card">
      <template #header>导入设置</template>
      <el-form label-width="90px" label-position="left">
        <el-form-item label="导入类型">
          <el-radio-group v-model="type" @change="result = null">
            <el-radio-button
              v-for="option in TYPE_OPTIONS"
              :key="option.value"
              :value="option.value"
            >
              {{ option.label }}
            </el-radio-button>
          </el-radio-group>
        </el-form-item>
        <p class="type-hint">{{ currentHint }}</p>
        <el-form-item label="数据格式">
          <el-radio-group v-model="format" @change="result = null">
            <el-radio-button value="CSV">CSV</el-radio-button>
            <el-radio-button value="JSON">JSON</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="导入内容">
          <div class="content-actions">
            <el-upload
              :auto-upload="false"
              :show-file-list="false"
              accept=".csv,.json,.txt"
              :on-change="handleFileChange"
            >
              <el-button size="small">读取本地文件</el-button>
            </el-upload>
            <el-button size="small" @click="fillTemplate">填入示例</el-button>
            <span class="content-hint">
              首行为表头（CSV），或对象数组（JSON）；支持中文表头，如 标题/作者/年份
            </span>
          </div>
          <el-input
            v-model="content"
            type="textarea"
            :rows="12"
            class="content-editor"
            placeholder="粘贴 CSV 或 JSON 内容，或点击上方读取本地文件"
          />
        </el-form-item>
      </el-form>
      <div class="submit-row">
        <el-button type="primary" :loading="submitting" @click="handleSubmit">
          开始导入
        </el-button>
      </div>
    </el-card>

    <el-card v-if="result" shadow="never" class="import-card">
      <template #header>
        <div class="result-header">
          <span>导入结果</span>
          <div class="result-stats">
            <el-tag size="small" type="success">成功 {{ result.success }}</el-tag>
            <el-tag size="small" type="warning">重复 {{ result.duplicate }}</el-tag>
            <el-tag size="small" type="danger">失败 {{ result.invalid }}</el-tag>
            <span class="total">共 {{ result.total }} 行</span>
          </div>
        </div>
      </template>
      <el-table :data="result.rows" size="small" max-height="420">
        <el-table-column prop="rowNumber" label="行号" width="80" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagType(row.status)">
              {{ statusLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="message" label="说明" min-width="240" show-overflow-tooltip />
        <el-table-column label="记录 ID" width="110">
          <template #default="{ row }">{{ row.targetId ?? '-' }}</template>
        </el-table-column>
      </el-table>
    </el-card>
    </template>

    <el-card v-else shadow="never" class="import-card" data-feature="zotero.import.card">
      <template #header>
        <div class="result-header">
          <span>从 Zotero 导入</span>
          <span class="total">项目 #{{ projectId }}</span>
        </div>
      </template>
      <ZoteroImportPanel :project-id="projectId" />
    </el-card>
  </section>
</template>

<style scoped>
.import-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.page-title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-xl);
  color: var(--color-text-primary);
}

.page-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.import-tabs {
  display: inline-flex;
  align-self: flex-start;
  gap: 2px;
  padding: 2px;
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.import-tab {
  padding: 6px 14px;
  font-family: inherit;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.import-tab:hover {
  color: var(--color-primary);
  background-color: var(--color-bg-surface);
}

.import-tab.is-active {
  font-weight: var(--font-weight-medium);
  color: var(--color-primary);
  background-color: var(--color-bg-surface);
  box-shadow: 0 1px 2px rgb(0 0 0 / 6%);
}

.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  flex-wrap: wrap;
}

.project-select {
  width: 280px;
}

.project-label {
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.limit-hint {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.import-card {
  border-radius: var(--radius-lg);
}

.type-hint {
  margin: calc(-1 * var(--space-1)) 0 var(--space-2) 90px;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.content-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex-wrap: wrap;
  margin-bottom: var(--space-2);
}

.content-hint {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.content-editor :deep(textarea) {
  font-family: var(--font-family-mono, monospace);
  font-size: 12px;
}

.submit-row {
  display: flex;
  justify-content: flex-end;
}

.result-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  flex-wrap: wrap;
}

.result-stats {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.total {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
