<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchPaperCitation } from '@/api/literature-extra'
import { isApiError } from '@/request/error'
import type { CitationFormat } from '@/types/literature-extra'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StateWrapper from '@/components/common/StateWrapper.vue'

interface Props {
  /** 文献 ID，由父组件（文献详情页）传入 */
  paperId: number
}

const props = defineProps<Props>()

/** 支持的引用格式，与后端 PaperCitationFormatter 对齐 */
const FORMAT_OPTIONS: Array<{ value: CitationFormat; label: string }> = [
  { value: 'GB_T_7714', label: 'GB/T 7714' },
  { value: 'APA', label: 'APA' },
  { value: 'IEEE', label: 'IEEE' },
]

const format = ref<CitationFormat>('GB_T_7714')
const text = ref('')
const loading = ref(false)
const errorMessage = ref('')

async function loadCitation(): Promise<void> {
  if (!props.paperId) {
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchPaperCitation(props.paperId, format.value)
    text.value = result.text
  } catch (error) {
    text.value = ''
    errorMessage.value = isApiError(error) ? error.message : '引用生成失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

/** 复制到剪贴板：非安全上下文或权限被拒时提示手动复制 */
async function copyCitation(): Promise<void> {
  if (!text.value) {
    return
  }
  try {
    await navigator.clipboard.writeText(text.value)
    ElMessage.success('引用已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择文本复制')
  }
}

watch(format, loadCitation)
onMounted(loadCitation)
</script>

<template>
  <el-card shadow="never" class="citation-panel">
    <template #header>
      <div class="card-header">
        <span class="card-title">引用格式</span>
        <el-radio-group v-model="format" size="small">
          <el-radio-button
            v-for="option in FORMAT_OPTIONS"
            :key="option.value"
            :value="option.value"
          >
            {{ option.label }}
          </el-radio-button>
        </el-radio-group>
      </div>
    </template>

    <StateWrapper
      :loading="loading"
      :error="errorMessage"
      :empty="!loading && !errorMessage && !text"
      @retry="loadCitation"
    >
      <template #loading>
        <LoadingSkeleton :rows="3" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadCitation" />
      </template>
      <template #empty>
        <EmptyState title="暂无引用文本" description="该文献缺少标题等元数据，无法生成格式化引用" />
      </template>

      <div class="citation-body">
        <p class="citation-text">{{ text }}</p>
        <el-button size="small" @click="copyCitation">复制引用</el-button>
      </div>
    </StateWrapper>
  </el-card>
</template>

<style scoped>
.citation-panel {
  margin-bottom: var(--space-4);
  border-radius: var(--radius-lg);
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.card-title {
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.citation-body {
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
}

.citation-text {
  flex: 1;
  margin: 0;
  padding: var(--space-3);
  font-family: var(--font-family-mono);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
  word-break: break-word;
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}
</style>
