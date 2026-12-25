<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { createKnowledge, updateKnowledge } from '@/api/knowledge'
import { fetchProjectPapers } from '@/api/paper'
import { isApiError } from '@/request/error'
import type { KnowledgeCreatePayload, KnowledgeItem, KnowledgeType } from '@/types/knowledge'
import { KNOWLEDGE_TYPE_OPTIONS } from '@/utils/knowledge'

interface Props {
  /** 弹窗可见性，由父组件通过 v-model:visible 控制 */
  visible: boolean
  projectId: number
  /** 待编辑的知识，null 表示新建 */
  item: KnowledgeItem | null
  /** 所属项目名称，用于编辑弹窗展示来源信息 */
  projectName?: string
}

const props = defineProps<Props>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  /** 保存成功，父组件据此刷新列表或详情 */
  saved: [item: KnowledgeItem]
}>()

/** 与后端校验保持一致：标签最多 20 个、标题 255 字、内容 20000 字 */
const MAX_TAGS = 20
const MAX_TITLE_LENGTH = 255
const MAX_CONTENT_LENGTH = 20000
const MAX_FIELD_LENGTH = 128
/** 项目内文献量远小于 100，一次取满即可 */
const PAPER_PAGE_SIZE = 100

interface PaperOption {
  paperId: number
  title: string
  pageCount: number | null
}

const title = ref('')
const content = ref('')
const knowledgeType = ref<KnowledgeType>('FINDING')
const researchField = ref('')
const tags = ref<string[]>([])
const correctionNote = ref('')
const sourcePaperId = ref<number | null>(null)
const sourcePage = ref<number>(1)
const papers = ref<PaperOption[]>([])
const papersLoading = ref(false)
const papersError = ref('')
const submitting = ref(false)
const errorMessage = ref('')

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const isEdit = computed(() => props.item !== null)

const projectDisplayName = computed(() => {
  const name = props.projectName?.trim()
  if (name) {
    return name
  }
  return props.projectId > 0 ? `项目 #${props.projectId}` : '—'
})

const sourcePaperDisplay = computed(() => props.item?.sourcePaperTitle?.trim() || '—')

/** 只有解析完成的文献才能作为来源证据 */
async function loadPapers(): Promise<void> {
  papersLoading.value = true
  papersError.value = ''
  try {
    const result = await fetchProjectPapers(props.projectId, {
      pageNum: 1,
      pageSize: PAPER_PAGE_SIZE,
    })
    papers.value = result.records
      .filter((paper) => paper.parseStatus === 'COMPLETED')
      .map((paper) => ({ paperId: paper.paperId, title: paper.title, pageCount: paper.pageCount }))
  } catch (error) {
    papers.value = []
    papersError.value = isApiError(error) ? error.message : '文献列表加载失败，可稍后重试'
  } finally {
    papersLoading.value = false
  }
}

watch(
  () => props.visible,
  (visible) => {
    if (!visible) {
      return
    }
    const current = props.item
    title.value = current?.title ?? ''
    content.value = current?.content ?? ''
    knowledgeType.value = current?.knowledgeType ?? 'FINDING'
    researchField.value = current?.researchField ?? ''
    tags.value = current ? [...current.tags] : []
    correctionNote.value = ''
    sourcePaperId.value = null
    sourcePage.value = 1
    papersError.value = ''
    errorMessage.value = ''
    // 编辑不涉及来源，只有新建才需要选择来源文献
    if (!current && props.projectId > 0) {
      void loadPapers()
    }
  },
)

function validate(): string {
  if (!title.value.trim()) {
    return '请填写知识标题'
  }
  if (title.value.trim().length > MAX_TITLE_LENGTH) {
    return '标题不能超过 255 字'
  }
  if (!content.value.trim()) {
    return '请填写知识内容'
  }
  if (content.value.trim().length > MAX_CONTENT_LENGTH) {
    return '内容不能超过 20000 字'
  }
  if (researchField.value.trim().length > MAX_FIELD_LENGTH) {
    return '研究领域不能超过 128 字'
  }
  if (tags.value.length > MAX_TAGS) {
    return '标签最多 20 个'
  }
  if (sourcePaperId.value !== null && sourcePage.value < 1) {
    return '页码必须大于 0'
  }
  return ''
}

async function handleSubmit(): Promise<void> {
  if (submitting.value) {
    return
  }
  const invalid = validate()
  if (invalid) {
    errorMessage.value = invalid
    return
  }
  submitting.value = true
  errorMessage.value = ''
  try {
    const base = {
      title: title.value.trim(),
      content: content.value.trim(),
      knowledgeType: knowledgeType.value,
      researchField: researchField.value.trim() || null,
      tags: [...tags.value],
    }
    const current = props.item
    const saved = current
      ? await updateKnowledge(current.id, {
          ...base,
          correctionNote: correctionNote.value.trim() || null,
        })
      : await createKnowledge(props.projectId, buildCreatePayload(base))
    ElMessage.success(isEdit.value ? '知识已保存，编辑历史已记录' : '已创建知识，当前为待审核状态')
    emit('saved', saved)
    dialogVisible.value = false
  } catch (error) {
    errorMessage.value = isApiError(error) ? error.message : '保存失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}

/** 新建时按「可选来源文献 + 页码」组装一条来源，未选文献则不传来源 */
function buildCreatePayload(base: {
  title: string
  content: string
  knowledgeType: KnowledgeType
  researchField: string | null
  tags: string[]
}): KnowledgeCreatePayload {
  const paperId = sourcePaperId.value
  return {
    ...base,
    sources: paperId === null ? [] : [{ paperId, pageNumber: sourcePage.value }],
  }
}
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    :title="isEdit ? '编辑知识' : '手工新建知识'"
    width="640px"
    :close-on-click-modal="false"
  >
    <el-alert
      v-if="errorMessage"
      class="form-alert"
      :title="errorMessage"
      type="error"
      :closable="false"
      show-icon
    />
    <el-form label-width="88px" label-position="top">
      <el-form-item label="标题" required>
        <el-input v-model="title" :maxlength="MAX_TITLE_LENGTH" show-word-limit placeholder="一句话概括这条知识" />
      </el-form-item>
      <el-form-item label="类型">
        <el-select v-model="knowledgeType" class="full-width">
          <el-option
            v-for="option in KNOWLEDGE_TYPE_OPTIONS"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
      </el-form-item>
      <template v-if="isEdit">
        <el-form-item label="来源论文">
          <div class="readonly-field" :title="sourcePaperDisplay">{{ sourcePaperDisplay }}</div>
        </el-form-item>
        <el-form-item label="所属项目">
          <div class="readonly-field" :title="projectDisplayName">{{ projectDisplayName }}</div>
        </el-form-item>
      </template>
      <el-form-item label="内容" required>
        <el-input
          v-model="content"
          type="textarea"
          :rows="6"
          :maxlength="MAX_CONTENT_LENGTH"
          show-word-limit
          placeholder="完整描述这条知识，便于审核与后续检索使用"
        />
      </el-form-item>
      <el-form-item label="研究领域">
        <el-input v-model="researchField" :maxlength="MAX_FIELD_LENGTH" placeholder="可选，例如：知识工程" />
      </el-form-item>
      <el-form-item label="标签">
        <el-select
          v-model="tags"
          class="full-width"
          multiple
          filterable
          allow-create
          default-first-option
          :multiple-limit="MAX_TAGS"
          placeholder="输入标签后按回车，最多 20 个"
        />
      </el-form-item>

      <el-form-item v-if="isEdit" label="纠错说明">
        <el-input
          v-model="correctionNote"
          maxlength="500"
          placeholder="说明本次修正了什么，例如：AI 抽取结论与原文不一致"
        />
        <p class="form-hint">编辑将标记为「已纠错」，修改前后的字段会写入编辑历史。</p>
      </el-form-item>

      <template v-if="!isEdit">
        <el-form-item label="来源文献">
          <el-select
            v-model="sourcePaperId"
            class="full-width"
            clearable
            :loading="papersLoading"
            placeholder="可选，选择已解析的项目文献"
          >
            <el-option
              v-for="paper in papers"
              :key="paper.paperId"
              :label="paper.title"
              :value="paper.paperId"
            />
          </el-select>
          <p v-if="papersError" class="form-hint form-hint--danger">{{ papersError }}</p>
          <p v-else-if="!papersLoading && papers.length === 0" class="form-hint">
            项目内暂无可选文献，来源可以留空，审核时按无来源处理。
          </p>
        </el-form-item>
        <el-form-item v-if="sourcePaperId !== null" label="证据页码">
          <el-input-number v-model="sourcePage" :min="1" :step="1" />
          <span class="form-hint">页码为 PDF 物理页序号，用于从知识跳转原文。</span>
        </el-form-item>
      </template>
    </el-form>

    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">
        {{ isEdit ? '保存' : '创建' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.form-alert {
  margin-bottom: var(--space-4);
}

.full-width {
  width: 100%;
}

.readonly-field {
  width: 100%;
  padding: 8px 12px;
  overflow: hidden;
  font-size: var(--font-size-sm);
  line-height: 1.5;
  color: var(--color-text-secondary);
  text-overflow: ellipsis;
  white-space: nowrap;
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.form-hint {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.form-hint--danger {
  color: var(--color-danger);
}
</style>
