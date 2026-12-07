<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { comparePapers } from '@/api/analysis'
import { isApiError } from '@/request/error'
import type { CompareResult, PartialCompareResult, StructuredCompareResult } from '@/types/analysis'
import { isUncertainValue } from '@/utils/analysis'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

/** 参与比较的文献，只需要 id 与标题用于表头与排除列表展示 */
interface ComparePaperOption {
  id: number
  title: string
}

interface CompareRow {
  dimension: string
  values: Record<number, string>
}

interface Props {
  /** 弹窗可见性，由父组件通过 v-model:visible 控制 */
  visible: boolean
  /** 当前选中的文献，2-4 篇 */
  papers: ComparePaperOption[]
}

const props = defineProps<Props>()

const emit = defineEmits<{ 'update:visible': [value: boolean] }>()

const loading = ref(false)
const errorMessage = ref('')
const compareResult = ref<CompareResult | null>(null)

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

function isStructuredResult(
  content: CompareResult['result'],
): content is StructuredCompareResult {
  return !!content && 'dimensions' in content
}

const structuredResult = computed<StructuredCompareResult | null>(() => {
  const content = compareResult.value?.result
  return content && isStructuredResult(content) ? content : null
})

const partialResult = computed<PartialCompareResult | null>(() => {
  const content = compareResult.value?.result
  return content && !isStructuredResult(content) ? content : null
})

/** 列=文献标题，按后端返回的实际参与文献顺序展示 */
const columns = computed<ComparePaperOption[]>(() => {
  const comparedIds = compareResult.value?.comparedPaperIds ?? []
  return comparedIds.map((paperId) => ({
    id: paperId,
    title: props.papers.find((paper) => paper.id === paperId)?.title ?? `文献 ${paperId}`,
  }))
})

/** 行=维度，每行按 paperId 索引各文献的取值 */
const rows = computed<CompareRow[]>(() => {
  const content = structuredResult.value
  if (!content) {
    return []
  }
  return content.dimensions.map((dimension) => {
    const values: Record<number, string> = {}
    dimension.items.forEach((item) => {
      values[item.paperId] = item.value
    })
    return { dimension: dimension.dimension, values }
  })
})

const compareSummary = computed(() => structuredResult.value?.summary ?? '')

const insufficient = computed(() => compareResult.value?.status === 'INSUFFICIENT')

function excludedTitle(paperId: number): string {
  return props.papers.find((paper) => paper.id === paperId)?.title ?? `文献 ${paperId}`
}

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadCompare(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  compareResult.value = null
  try {
    compareResult.value = await comparePapers(props.papers.map((paper) => paper.id))
  } catch (error) {
    errorMessage.value = resolveErrorMessage(error, '对比失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      void loadCompare()
    }
  },
)
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    title="多文献对比"
    width="880px"
    :close-on-click-modal="false"
  >
    <div v-if="loading" class="compare-state">
      <LoadingSkeleton :rows="6" />
    </div>

    <div v-else-if="errorMessage" class="compare-state">
      <el-alert :title="errorMessage" type="error" :closable="false" show-icon />
      <el-button class="retry-button" size="small" @click="loadCompare">重新对比</el-button>
    </div>

    <template v-else-if="compareResult">
      <el-alert
        v-if="insufficient"
        class="compare-alert"
        type="warning"
        :closable="false"
        show-icon
        title="可比较文献不足 2 篇"
        description="至少需要 2 篇已解析完成的文献才能生成对比结果，请重新选择后再试。"
      />

      <el-alert
        v-else-if="compareResult.status === 'PARTIAL'"
        class="compare-alert"
        type="warning"
        :closable="false"
        show-icon
        title="模型输出不是合法的结构化 JSON，本次仅返回原文结果"
        :description="partialResult?.notice ?? '请以原文为准或稍后重新对比。'"
      />

      <div v-if="compareResult.excluded.length > 0" class="excluded-block">
        <p class="excluded-title">以下文献已被排除，不参与本次对比：</p>
        <ul class="excluded-list">
          <li v-for="item in compareResult.excluded" :key="item.paperId" class="excluded-item">
            <span class="excluded-name">{{ excludedTitle(item.paperId) }}</span>
            <span class="excluded-reason">{{ item.reason }}</span>
          </li>
        </ul>
      </div>

      <el-table v-if="rows.length > 0" :data="rows" border class="compare-table">
        <el-table-column prop="dimension" label="维度" width="120" fixed />
        <el-table-column
          v-for="column in columns"
          :key="column.id"
          :label="column.title"
          min-width="220"
        >
          <template #default="{ row }">
            <span
              class="compare-value"
              :class="{ 'is-uncertain': isUncertainValue(row.values[column.id]) }"
            >
              {{ row.values[column.id] || '—' }}
            </span>
          </template>
        </el-table-column>
      </el-table>

      <p v-else-if="!insufficient" class="compare-empty">模型未返回可展示的对比维度</p>

      <p v-if="compareSummary" class="compare-summary">{{ compareSummary }}</p>

      <el-collapse v-if="partialResult" class="raw-collapse">
        <el-collapse-item title="查看模型原文" name="raw">
          <pre class="raw-text">{{ partialResult.rawText }}</pre>
        </el-collapse-item>
      </el-collapse>
    </template>

    <template #footer>
      <el-button @click="dialogVisible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.compare-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-3);
}

.retry-button {
  align-self: center;
}

.compare-alert {
  margin-bottom: var(--space-3);
}

.excluded-block {
  margin-bottom: var(--space-3);
  padding: var(--space-3);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.excluded-title {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
}

.excluded-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin: 0;
  padding: 0;
  list-style: none;
}

.excluded-item {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  font-size: var(--font-size-sm);
}

.excluded-name {
  color: var(--color-text-primary);
}

.excluded-reason {
  color: var(--color-text-tertiary);
}

.compare-table {
  width: 100%;
}

.compare-value {
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
}

.compare-value.is-uncertain {
  color: var(--color-text-tertiary);
}

.compare-empty {
  margin: 0;
  padding: var(--space-6);
  text-align: center;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.compare-summary {
  margin: var(--space-3) 0 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.raw-collapse {
  margin-top: var(--space-3);
}

.raw-text {
  margin: 0;
  padding: var(--space-3);
  max-height: 320px;
  overflow: auto;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-sm);
}
</style>
