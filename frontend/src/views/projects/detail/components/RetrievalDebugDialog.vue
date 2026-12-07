<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { previewRetrieval, requestEmbedding } from '@/api/retrieval'
import { isApiError } from '@/request/error'
import type { RetrievalItem, RetrievalPreview } from '@/types/retrieval'

interface Props {
  /** 弹窗可见性，由父组件通过 v-model:visible 控制 */
  visible: boolean
  projectId: number
}

const props = defineProps<Props>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
}>()

const TOP_K_OPTIONS = [3, 5, 8, 10]

const query = ref('')
const topK = ref(8)
const loading = ref(false)
const errorMessage = ref('')
const result = ref<RetrievalPreview | null>(null)
const embeddingSubmitting = ref(false)

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const modeLabel = computed(() => {
  if (!result.value) {
    return ''
  }
  return result.value.mode === 'HYBRID' ? '双路召回' : '仅关键词（降级）'
})

watch(
  () => props.visible,
  (visible) => {
    if (!visible) {
      return
    }
    query.value = ''
    topK.value = 8
    errorMessage.value = ''
    result.value = null
  },
)

function describeItem(item: RetrievalItem): string {
  if (item.type === 'KNOWLEDGE') {
    return `知识 #${item.knowledgeId ?? '-'}`
  }
  const page = item.pageNumber === null ? '-' : item.pageNumber
  return `文献 #${item.paperId ?? '-'} · 第 ${page} 页`
}

function itemTitle(item: RetrievalItem): string {
  if (item.type === 'KNOWLEDGE') {
    return item.title || '未命名知识'
  }
  return item.sectionTitle || '文献片段'
}

async function handleSearch(): Promise<void> {
  const keyword = query.value.trim()
  if (!keyword) {
    ElMessage.warning('请输入检索内容')
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    result.value = await previewRetrieval(props.projectId, keyword, topK.value)
  } catch (error) {
    result.value = null
    errorMessage.value = isApiError(error) ? error.message : '检索失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function handleRebuild(): Promise<void> {
  embeddingSubmitting.value = true
  try {
    const task = await requestEmbedding(props.projectId)
    ElMessage.success(`向量任务已提交（#${task.id}），完成后可在任务中心查看`)
  } catch (error) {
    ElMessage.error(isApiError(error) ? error.message : '向量任务提交失败，请稍后重试')
  } finally {
    embeddingSubmitting.value = false
  }
}
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    title="检索调试面板（仅开发环境）"
    width="720px"
    :close-on-click-modal="false"
  >
    <p class="dialog-desc">
      双路召回（向量 + 关键词）后按 0.6 / 0.4 加权重排，仅召回本项目文献分块与已审核知识。
      无可用向量时自动降级为关键词检索。
    </p>

    <div class="query-row">
      <el-input
        v-model="query"
        placeholder="输入要检索的问题或关键词，回车开始检索"
        clearable
        @keyup.enter="handleSearch"
      />
      <el-select v-model="topK" class="topk-select">
        <el-option v-for="value in TOP_K_OPTIONS" :key="value" :label="`Top ${value}`" :value="value" />
      </el-select>
      <el-button type="primary" :loading="loading" @click="handleSearch">检索</el-button>
      <el-button :loading="embeddingSubmitting" @click="handleRebuild">重建向量</el-button>
    </div>

    <el-alert
      v-if="errorMessage"
      class="result-alert"
      :title="errorMessage"
      type="error"
      :closable="false"
      show-icon
    />
    <el-alert
      v-else-if="result?.degraded"
      class="result-alert"
      :title="
        result.vectorReady
          ? '查询向量生成失败，已降级为纯关键词检索'
          : '项目内暂无可用向量，已降级为纯关键词检索'
      "
      type="warning"
      :closable="false"
      show-icon
    />

    <template v-if="result">
      <div class="result-summary">
        <el-tag :type="result.mode === 'HYBRID' ? 'success' : 'warning'" size="small">
          {{ modeLabel }}
        </el-tag>
        <span class="summary-text">
          命中 {{ result.items.length }} 条 · 耗时 {{ result.elapsedMs }}ms · 可召回上限 {{ result.topK }} 条
        </span>
      </div>

      <div v-if="result.items.length === 0" class="empty-hint">
        没有命中任何片段，可尝试更换关键词或先重建向量。
      </div>

      <ul v-else class="hit-list">
        <li v-for="item in result.items" :key="`${item.type}-${item.chunkId ?? item.knowledgeId}`" class="hit-item">
          <div class="hit-header">
            <div class="hit-heading">
              <el-tag :type="item.type === 'KNOWLEDGE' ? 'success' : 'info'" size="small">
                {{ item.type === 'KNOWLEDGE' ? '知识条目' : '文献片段' }}
              </el-tag>
              <span class="hit-title">{{ itemTitle(item) }}</span>
            </div>
            <span class="hit-score">总分 {{ item.score.toFixed(3) }}</span>
          </div>
          <p class="hit-meta">
            {{ describeItem(item) }} · 向量 {{ item.vectorScore.toFixed(3) }} · 关键词
            {{ item.keywordScore.toFixed(3) }}
          </p>
          <p class="hit-text">{{ item.text }}</p>
        </li>
      </ul>

      <el-collapse v-if="result.context" class="context-panel">
        <el-collapse-item title="上下文构建结果（按 token 预算裁剪）" name="context">
          <pre class="context-text">{{ result.context }}</pre>
        </el-collapse-item>
      </el-collapse>
    </template>

    <template #footer>
      <el-button @click="dialogVisible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.dialog-desc {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.query-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.topk-select {
  width: 108px;
  flex: none;
}

.result-alert {
  margin-top: var(--space-3);
}

.result-summary {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-3);
}

.summary-text {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.empty-hint {
  margin-top: var(--space-3);
  padding: var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
  text-align: center;
  background-color: var(--color-bg-page);
  border-radius: var(--radius-md);
}

.hit-list {
  max-height: 360px;
  margin: var(--space-3) 0 0;
  padding: 0;
  overflow-y: auto;
  list-style: none;
}

.hit-item {
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.hit-item + .hit-item {
  margin-top: var(--space-2);
}

.hit-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.hit-heading {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
}

.hit-title {
  overflow: hidden;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.hit-score {
  flex: none;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.hit-meta {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.hit-text {
  display: -webkit-box;
  margin: var(--space-2) 0 0;
  overflow: hidden;
  font-size: var(--font-size-sm);
  line-height: 1.6;
  color: var(--color-text-secondary);
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 4;
}

.context-panel {
  margin-top: var(--space-3);
}

.context-text {
  margin: 0;
  font-family: inherit;
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
}
</style>
