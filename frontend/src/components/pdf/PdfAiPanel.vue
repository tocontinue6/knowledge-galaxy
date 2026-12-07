<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { assistPaperSelection, saveSelectionKnowledge } from '@/api/annotation'
import { isApiError } from '@/request/error'
import type { AssistAction } from '@/types/annotation'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StateWrapper from '@/components/common/StateWrapper.vue'

/** 保存为知识时的标题兜底长度：取选中文本前 24 字 */
const TITLE_PREVIEW = 24

const ACTIONS: ReadonlyArray<{ label: string; action: AssistAction }> = [
  { label: '解释', action: 'EXPLAIN' },
  { label: '总结', action: 'SUMMARIZE' },
  { label: '翻译', action: 'TRANSLATE' },
]

interface Props {
  paperId: number
  pageNumber: number
  /** 为 0 表示当前未关联项目，此时禁止保存为知识 */
  projectId: number
  /** 当前选中文本，由阅读器在选区变化时传入 */
  selectedText: string
}

const props = defineProps<Props>()

const loading = ref(false)
const errorMessage = ref('')
const answer = ref('')
const saving = ref(false)
const lastAction = ref<AssistAction>('EXPLAIN')
const lastQuestion = ref('')
const askQuestion = ref('')

const hasSelection = computed(() => props.selectedText.trim().length > 0)
const canSave = computed(() => hasSelection.value && props.projectId > 0)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function buildTitle(text: string): string {
  const flat = text.replace(/\s+/g, ' ').trim()
  return flat.length > TITLE_PREVIEW ? flat.slice(0, TITLE_PREVIEW) : flat
}

/** 清空 AI 结果与错误，选中文本本身由父组件控制 */
function clear(): void {
  answer.value = ''
  errorMessage.value = ''
}

/** 执行选中文本 AI 处理：失败保留可重试的错误态 */
async function run(action: AssistAction, question?: string): Promise<void> {
  const text = props.selectedText.trim()
  if (!text) {
    ElMessage.warning('请先在 PDF 中选中文本')
    return
  }
  if (action === 'ASK' && (!question || !question.trim())) {
    ElMessage.warning('请输入追问内容')
    return
  }
  if (!props.paperId || loading.value) {
    return
  }
  lastAction.value = action
  lastQuestion.value = question?.trim() ?? ''
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await assistPaperSelection(props.paperId, {
      action,
      selectedText: text,
      pageNumber: props.pageNumber,
      question: action === 'ASK' ? lastQuestion.value : undefined,
    })
    answer.value = result.text
  } catch (error) {
    answer.value = ''
    errorMessage.value = resolveErrorMessage(error, 'AI 处理失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

/** 保存为知识：有 AI 结果时以结果为主体，并附带原文引用 */
async function saveAsKnowledge(): Promise<void> {
  const text = props.selectedText.trim()
  if (!text) {
    ElMessage.warning('请先在 PDF 中选中文本')
    return
  }
  if (props.projectId <= 0) {
    ElMessage.warning('当前文献未关联项目，无法保存为知识')
    return
  }
  if (saving.value) {
    return
  }
  saving.value = true
  try {
    const content = answer.value ? `${answer.value}\n\n> 原文：${text}` : text
    await saveSelectionKnowledge(props.projectId, props.paperId, {
      title: buildTitle(text),
      content,
      pageNumber: props.pageNumber,
      selectedText: text,
    })
    ElMessage.success('已保存为待审核知识，可在项目知识库中查看')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '保存失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}

// 选区变化后旧结果不再对应当前文本，直接清空，避免误读
watch(
  () => props.selectedText,
  () => {
    clear()
  },
)

defineExpose({ run, saveAsKnowledge, clear })
</script>

<template>
  <section class="ai-panel">
    <header class="ai-header">
      <h3 class="ai-title">AI 助手</h3>
      <el-button v-if="answer || errorMessage" link size="small" @click="clear">清空</el-button>
    </header>

    <div class="ai-selection">
      <p class="ai-section-label">当前选中</p>
      <p v-if="hasSelection" class="ai-quote">{{ selectedText }}</p>
      <p v-else class="ai-hint">在左侧 PDF 中拖选文本，出现浮动工具条后可解释、总结、翻译或高亮</p>
    </div>

    <div class="ai-actions">
      <el-button
        v-for="item in ACTIONS"
        :key="item.action"
        size="small"
        :disabled="!hasSelection || loading"
        @click="run(item.action)"
      >
        {{ item.label }}
      </el-button>
      <el-button size="small" type="primary" :loading="saving" :disabled="!canSave" @click="saveAsKnowledge">
        保存为知识
      </el-button>
    </div>

    <div class="ask-row">
      <el-input
        v-model="askQuestion"
        size="small"
        placeholder="针对选中文本继续追问"
        :disabled="!hasSelection || loading"
        @keyup.enter="run('ASK', askQuestion)"
      />
      <el-button
        size="small"
        :disabled="!hasSelection || loading || !askQuestion.trim()"
        @click="run('ASK', askQuestion)"
      >
        追问
      </el-button>
    </div>
    <p v-if="hasSelection && !canSave" class="ai-hint">
      当前文献未关联项目，暂不能保存为知识
    </p>

    <div class="ai-result">
      <StateWrapper
        :loading="loading"
        :error="errorMessage"
        :empty="!answer"
        @retry="run(lastAction, lastQuestion)"
      >
        <template #loading>
          <LoadingSkeleton :rows="4" />
        </template>
        <template #error>
          <ErrorState :message="errorMessage" @retry="run(lastAction, lastQuestion)" />
        </template>
        <template #empty>
          <EmptyState
            title="暂无 AI 结果"
            description="选中文本后点击解释 / 总结 / 翻译，结果会显示在这里"
          />
        </template>
        <p class="ai-answer">{{ answer }}</p>
      </StateWrapper>
    </div>
  </section>
</template>

<style scoped>
.ai-panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  height: 100%;
  min-height: 0;
  padding: var(--space-4);
}

.ai-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.ai-title {
  margin: 0;
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.ai-selection {
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.ai-section-label {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.ai-quote {
  margin: 0;
  max-height: 120px;
  overflow: auto;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.ai-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.ai-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

.ask-row {
  display: flex;
  gap: var(--space-2);
}

.ai-result {
  flex: 1;
  min-height: 0;
  overflow: auto;
}

.ai-answer {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
  white-space: pre-wrap;
}
</style>
