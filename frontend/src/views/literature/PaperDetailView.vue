<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { fetchPaper, updatePaper } from '@/api/paper'
import { isApiError } from '@/request/error'
import type { Paper, PaperUpdatePayload } from '@/types/paper'
import { formatDateTime } from '@/utils/format'
import BackLink from '@/components/common/BackLink.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StatusTag from '@/components/common/StatusTag.vue'
import PaperSummaryPanel from './components/PaperSummaryPanel.vue'
import CitationPanel from './components/CitationPanel.vue'
import PaperReferencesPanel from './components/PaperReferencesPanel.vue'
import PaperVersionsPanel from './components/PaperVersionsPanel.vue'
import ReferencePaperDialog from '@/components/reference/ReferencePaperDialog.vue'

interface PaperFormModel {
  title: string
  authors: string[]
  keywords: string[]
  /** 输入框未填时为 undefined，提交时统一转为 null */
  publicationYear: number | undefined
  journal: string
  doi: string
  abstractText: string
}

/** 元数据来源展示文案，未知来源原样展示 */
const METADATA_SOURCE_LABELS: Record<string, string> = {
  AUTO: '自动解析',
  MANUAL: '人工修正',
}

const route = useRoute()
const router = useRouter()

const paperId = computed(() => Number(route.params.paperId ?? 0))
const referenceDialogVisible = ref(false)

const paper = ref<Paper | null>(null)
const extraTab = ref('citation')
const loading = ref(true)
const errorMessage = ref('')
const submitting = ref(false)
const formErrorMessage = ref('')
const formRef = ref<FormInstance>()

const form = reactive<PaperFormModel>({
  title: '',
  authors: [],
  keywords: [],
  publicationYear: undefined,
  journal: '',
  doi: '',
  abstractText: '',
})

/** 标题去除首尾空白后仍不能为空，与后端 @NotBlank 校验一致 */
function validateTitle(_rule: unknown, value: string, callback: (error?: Error) => void): void {
  if (!value || !value.trim()) {
    callback(new Error('请输入文献标题'))
    return
  }
  callback()
}

const rules: FormRules = {
  title: [
    { validator: validateTitle, trigger: 'blur' },
    { max: 500, message: '标题不能超过 500 个字符', trigger: 'blur' },
  ],
  journal: [{ max: 255, message: '期刊名不能超过 255 个字符', trigger: 'blur' }],
  doi: [{ max: 128, message: 'DOI 不能超过 128 个字符', trigger: 'blur' }],
  abstractText: [{ max: 20000, message: '摘要不能超过 20000 个字符', trigger: 'blur' }],
}

const metadataSourceLabel = computed(() => {
  const source = paper.value?.metadataSource
  if (!source) {
    return '—'
  }
  return METADATA_SOURCE_LABELS[source] ?? source
})

const canRead = computed(() => paper.value?.parseStatus === 'COMPLETED')

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function fillForm(item: Paper): void {
  form.title = item.title
  form.authors = [...item.authors]
  form.keywords = [...item.keywords]
  form.publicationYear = item.publicationYear ?? undefined
  form.journal = item.journal ?? ''
  form.doi = item.doi ?? ''
  form.abstractText = item.abstractText ?? ''
  formErrorMessage.value = ''
  formRef.value?.clearValidate()
}

async function loadPaper(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchPaper(paperId.value)
    paper.value = result
    fillForm(result)
  } catch (error) {
    paper.value = null
    errorMessage.value = resolveErrorMessage(error, '文献加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

watch(paperId, loadPaper, { immediate: true })

/** 重置为最近一次保存成功的元数据，避免误改后无法回退 */
function resetForm(): void {
  if (paper.value) {
    fillForm(paper.value)
  }
}

/** 空字符串统一转为 null，空作者与空关键词直接丢弃 */
function buildPayload(): PaperUpdatePayload {
  return {
    title: form.title.trim(),
    authors: form.authors.map((author) => author.trim()).filter(Boolean),
    keywords: form.keywords.map((keyword) => keyword.trim()).filter(Boolean),
    publicationYear: form.publicationYear ?? null,
    journal: form.journal.trim() || null,
    doi: form.doi.trim() || null,
    abstractText: form.abstractText.trim() || null,
  }
}

async function handleSubmit(): Promise<void> {
  if (submitting.value || !formRef.value) {
    return
  }
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  submitting.value = true
  formErrorMessage.value = ''
  try {
    const updated = await updatePaper(paperId.value, buildPayload())
    paper.value = updated
    fillForm(updated)
    ElMessage.success('文献元数据已保存')
  } catch (error) {
    formErrorMessage.value = resolveErrorMessage(error, '保存失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}

/** 项目内打开详情时携带项目 id：阅读与返回都留在该项目 */
const projectId = computed(() => {
  const raw = route.query.projectId
  const value = Number(Array.isArray(raw) ? raw[0] : raw)
  return Number.isFinite(value) && value > 0 ? Math.trunc(value) : 0
})

function openReader(): void {
  void router.push({
    name: 'literature-read',
    params: { paperId: paperId.value },
    query: projectId.value ? { projectId: String(projectId.value) } : {},
  })
}

function backToLiterature(): void {
  if (projectId.value) {
    void router.push(`/projects/${projectId.value}/literature`)
    return
  }
  void router.push({ name: 'literature' })
}
</script>

<template>
  <section class="paper-detail">
    <div v-if="loading" class="detail-state">
      <LoadingSkeleton :rows="8" />
    </div>

    <div v-else-if="errorMessage" class="detail-state">
      <ErrorState :message="errorMessage" @retry="loadPaper" />
      <el-button class="state-back" size="small" @click="backToLiterature">返回文献列表</el-button>
    </div>

    <template v-else-if="paper">
      <header class="page-header">
        <div class="heading">
          <h2 class="page-title">{{ paper.title }}</h2>
          <p class="page-desc">文献元数据为所有关联项目共享，修改后对所有项目生效。</p>
        </div>
        <div class="header-actions">
          <BackLink label="返回文献列表" @click="backToLiterature" />
          <el-tooltip
            :disabled="canRead"
            content="解析完成后可阅读"
            placement="top"
          >
            <span class="action-wrap">
              <el-button type="primary" size="small" :disabled="!canRead" @click="openReader">
                阅读
              </el-button>
            </span>
          </el-tooltip>
        </div>
      </header>

      <el-card v-if="projectId > 0" shadow="never" class="detail-card">
        <div class="reference-entry">
          <div class="reference-entry-text">
            <p class="reference-entry-title">引用论文自动获取</p>
            <p class="reference-entry-desc">
              提取本文参考文献，检索真实元数据与摘要，通过 AI 精筛区分研究内容与方法相关性后勾选纳入项目文献。
            </p>
          </div>
          <el-button type="primary" plain @click="referenceDialogVisible = true">
            打开引用论文选择
          </el-button>
        </div>
      </el-card>

      <el-card shadow="never" class="detail-card">
        <el-descriptions :column="3" border>
          <el-descriptions-item label="解析状态">
            <StatusTag :status="paper.parseStatus" />
          </el-descriptions-item>
          <el-descriptions-item label="总页数">{{ paper.pageCount ?? '—' }}</el-descriptions-item>
          <el-descriptions-item label="分块数">{{ paper.chunkCount ?? '—' }}</el-descriptions-item>
          <el-descriptions-item label="元数据来源">{{ metadataSourceLabel }}</el-descriptions-item>
          <el-descriptions-item label="语言">{{ paper.language || '—' }}</el-descriptions-item>
          <el-descriptions-item label="创建时间">
            {{ formatDateTime(paper.createdAt) }}
          </el-descriptions-item>
        </el-descriptions>
      </el-card>

      <PaperSummaryPanel :paper-id="paperId" :parse-status="paper.parseStatus" />

      <el-card shadow="never" class="detail-card">
        <el-tabs v-model="extraTab">
          <el-tab-pane label="引用格式" name="citation">
            <CitationPanel :paper-id="paperId" />
          </el-tab-pane>
          <el-tab-pane label="引用关系" name="references">
            <PaperReferencesPanel :paper-id="paperId" />
          </el-tab-pane>
          <el-tab-pane label="版本档案" name="versions">
            <PaperVersionsPanel :paper-id="paperId" />
          </el-tab-pane>
        </el-tabs>
      </el-card>

      <el-card shadow="never" class="detail-card">
        <template #header>
          <div class="card-header">
            <span class="card-title">编辑元数据</span>
            <span class="card-hint">标题必填且不超过 500 字，作者与关键词支持多值</span>
          </div>
        </template>

        <el-alert
          v-if="formErrorMessage"
          class="form-alert"
          :title="formErrorMessage"
          type="error"
          :closable="false"
          show-icon
        />

        <el-form
          ref="formRef"
          :model="form"
          :rules="rules"
          label-position="top"
          @submit.prevent="handleSubmit"
        >
          <el-form-item label="标题" prop="title" required>
            <el-input v-model="form.title" maxlength="500" show-word-limit placeholder="文献标题" />
          </el-form-item>

          <el-form-item label="作者">
            <el-select
              v-model="form.authors"
              class="multi-select"
              multiple
              filterable
              allow-create
              default-first-option
              :multiple-limit="50"
              placeholder="输入作者姓名后按回车"
            />
          </el-form-item>

          <el-form-item label="关键词">
            <el-select
              v-model="form.keywords"
              class="multi-select"
              multiple
              filterable
              allow-create
              default-first-option
              :multiple-limit="100"
              placeholder="输入关键词后按回车"
            />
          </el-form-item>

          <el-row :gutter="16">
            <el-col :span="8">
              <el-form-item label="发表年份">
                <el-input-number
                  v-model="form.publicationYear"
                  class="year-input"
                  :min="1000"
                  :max="2100"
                  controls-position="right"
                />
              </el-form-item>
            </el-col>
            <el-col :span="16">
              <el-form-item label="期刊" prop="journal">
                <el-input v-model="form.journal" maxlength="255" placeholder="期刊名称" />
              </el-form-item>
            </el-col>
          </el-row>

          <el-form-item label="DOI" prop="doi">
            <el-input v-model="form.doi" maxlength="128" placeholder="例如：10.1000/xyz123" />
          </el-form-item>

          <el-form-item label="摘要" prop="abstractText">
            <el-input
              v-model="form.abstractText"
              type="textarea"
              :rows="6"
              maxlength="20000"
              show-word-limit
              placeholder="文献摘要"
            />
          </el-form-item>

          <div class="form-actions">
            <el-button @click="resetForm">重置</el-button>
            <el-button type="primary" :loading="submitting" @click="handleSubmit">保存</el-button>
          </div>
        </el-form>
      </el-card>

      <ReferencePaperDialog
        v-if="projectId > 0"
        v-model:visible="referenceDialogVisible"
        :project-id="projectId"
        :paper-id="paperId"
        :paper-title="paper.title"
      />
    </template>
  </section>
</template>

<style scoped>
.detail-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-3);
}

.state-back {
  align-self: center;
}

.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  margin-bottom: var(--space-5);
}

.heading {
  min-width: 0;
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

.header-actions {
  display: flex;
  flex: none;
  gap: var(--space-2);
}

/* 禁用态按钮不触发鼠标事件，需要外层容器承载提示 */
.action-wrap {
  display: inline-flex;
}

.detail-card {
  margin-bottom: var(--space-4);
  border-radius: var(--radius-lg);
}

.reference-entry {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
}

.reference-entry-text {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  min-width: 0;
}

.reference-entry-title {
  margin: 0;
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-primary);
}

.reference-entry-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.card-header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-3);
}

.card-title {
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.card-hint {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.form-alert {
  margin-bottom: var(--space-4);
}

.multi-select {
  width: 100%;
}

.year-input {
  width: 100%;
}

.form-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
}
</style>
