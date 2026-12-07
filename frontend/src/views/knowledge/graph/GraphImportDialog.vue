<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { importKnowledgeGraph } from '@/api/graph'
import { isApiError } from '@/request/error'
import type { GraphImportEdge, GraphImportNode, GraphImportResult } from '@/types/graph'

const props = defineProps<{ visible: boolean; projectId: number }>()
const emit = defineEmits<{
  'update:visible': [value: boolean]
  imported: []
}>()

const mode = ref<'json' | 'csv'>('json')
const content = ref('')
const submitting = ref(false)
const errorMessage = ref('')
const result = ref<GraphImportResult | null>(null)
const fileInputRef = ref<HTMLInputElement | null>(null)

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const JSON_PLACEHOLDER = `{
  "nodes": [
    {"title": "研究问题", "content": "节点内容", "knowledgeType": "CONCEPT"}
  ],
  "edges": [
    {"sourceTitle": "研究问题", "targetTitle": "研究方法", "relationType": "PREREQUISITE", "label": "前置"}
  ]
}`

const CSV_PLACEHOLDER = `sourceTitle,targetTitle,relationType,label
研究问题,研究方法,PREREQUISITE,前置知识
研究方法,实验结果,SUPPORTS,支持`

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      mode.value = 'json'
      content.value = ''
      errorMessage.value = ''
      result.value = null
    }
  },
)

function openFilePicker(): void {
  fileInputRef.value?.click()
}

async function handleFileChange(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) {
    return
  }
  content.value = await file.text()
  mode.value = file.name.toLowerCase().endsWith('.csv') ? 'csv' : 'json'
  input.value = ''
}

function parseJson(raw: string): { nodes: GraphImportNode[]; edges: GraphImportEdge[] } {
  const parsed: unknown = JSON.parse(raw)
  if (Array.isArray(parsed)) {
    return { nodes: [], edges: parsed as GraphImportEdge[] }
  }
  if (parsed && typeof parsed === 'object') {
    const record = parsed as { nodes?: GraphImportNode[]; edges?: GraphImportEdge[] }
    return { nodes: record.nodes ?? [], edges: record.edges ?? [] }
  }
  throw new Error('JSON 结构不正确')
}

/** 极简 CSV 行解析：支持双引号包裹与转义双引号 */
function parseCsvLine(line: string): string[] {
  const cells: string[] = []
  let current = ''
  let quoted = false
  for (let index = 0; index < line.length; index += 1) {
    const char = line[index]
    if (char === '"') {
      if (quoted && line[index + 1] === '"') {
        current += '"'
        index += 1
      } else {
        quoted = !quoted
      }
      continue
    }
    if (char === ',' && !quoted) {
      cells.push(current.trim())
      current = ''
      continue
    }
    current += char
  }
  cells.push(current.trim())
  return cells
}

function parseCsv(raw: string): { nodes: GraphImportNode[]; edges: GraphImportEdge[] } {
  const lines = raw
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter(Boolean)
  if (lines.length === 0) {
    throw new Error('CSV 内容为空')
  }
  const header = parseCsvLine(lines[0]).map((cell) => cell.toLowerCase())
  const hasHeader = header.includes('sourcetitle') || header.includes('起点') || header.includes('source')
  const rows = hasHeader ? lines.slice(1) : lines
  const titles = new Set<string>()
  const edges: GraphImportEdge[] = []
  rows.forEach((line, index) => {
    const cells = parseCsvLine(line)
    const sourceTitle = cells[0]
    const targetTitle = cells[1]
    if (!sourceTitle || !targetTitle) {
      throw new Error(`第 ${index + 1} 行缺少起点或终点`)
    }
    titles.add(sourceTitle)
    titles.add(targetTitle)
    edges.push({
      sourceTitle,
      targetTitle,
      relationType: (cells[2] as GraphImportEdge['relationType']) || 'RELATED_TO',
      label: cells[3] || undefined,
      description: cells[4] || undefined,
    })
  })
  return {
    nodes: Array.from(titles).map((title) => ({ title, content: title })),
    edges,
  }
}

async function handleSubmit(): Promise<void> {
  if (!props.projectId || submitting.value) {
    return
  }
  if (!content.value.trim()) {
    errorMessage.value = '请粘贴 JSON/CSV 内容或选择文件'
    return
  }
  submitting.value = true
  errorMessage.value = ''
  result.value = null
  try {
    const payload = mode.value === 'json' ? parseJson(content.value) : parseCsv(content.value)
    if (payload.nodes.length === 0 && payload.edges.length === 0) {
      errorMessage.value = '没有可导入的节点或关系'
      return
    }
    result.value = await importKnowledgeGraph(props.projectId, payload)
    ElMessage.success(
      `导入完成：新增 ${result.value.createdNodes} 个节点、${result.value.createdEdges} 条关系`,
    )
    emit('imported')
  } catch (error) {
    if (error instanceof SyntaxError) {
      errorMessage.value = 'JSON 解析失败，请检查格式'
    } else if (error instanceof Error && !isApiError(error)) {
      errorMessage.value = error.message
    } else {
      errorMessage.value = isApiError(error) && error.message ? error.message : '导入失败'
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog v-model="dialogVisible" title="导入知识图谱" width="640px" :close-on-click-modal="false">
    <div class="import-toolbar">
      <div class="mode-switch">
        <button type="button" :class="{ 'is-active': mode === 'json' }" @click="mode = 'json'">
          JSON
        </button>
        <button type="button" :class="{ 'is-active': mode === 'csv' }" @click="mode = 'csv'">
          CSV
        </button>
      </div>
      <input ref="fileInputRef" type="file" accept=".json,.csv,text/csv,application/json" hidden @change="handleFileChange" />
      <el-button size="small" @click="openFilePicker">选择文件</el-button>
    </div>

    <p class="dialog-desc">
      节点按 id 或标题复用，缺失时创建待审核概念节点；关系端点可用标题指定，导入后直接进入正式图谱。
    </p>

    <el-input
      v-model="content"
      type="textarea"
      :rows="12"
      :placeholder="mode === 'json' ? JSON_PLACEHOLDER : CSV_PLACEHOLDER"
      class="content-input"
    />

    <el-alert
      v-if="errorMessage"
      class="form-alert"
      :title="errorMessage"
      type="error"
      :closable="false"
      show-icon
    />
    <el-alert
      v-if="result"
      class="form-alert"
      type="success"
      :closable="false"
      show-icon
      :title="`新增 ${result.createdNodes} 个节点、${result.createdEdges} 条关系；复用 ${result.reusedNodes} 个节点，跳过 ${result.skippedEdges} 条重复关系`"
    />

    <template #footer>
      <el-button @click="dialogVisible = false">关闭</el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">开始导入</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.import-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--space-3);
}

.mode-switch {
  display: inline-flex;
  padding: 2px;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.mode-switch button {
  padding: var(--space-1) var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.mode-switch button.is-active {
  color: var(--color-text-primary);
  background-color: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
}

.dialog-desc {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.content-input :deep(textarea) {
  font-family: var(--font-family-mono);
  font-size: var(--font-size-xs);
  line-height: 1.6;
}

.form-alert {
  margin-top: var(--space-3);
}
</style>
