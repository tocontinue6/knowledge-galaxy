<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createPaperVersion,
  deletePaperVersion,
  fetchPaperVersions,
} from '@/api/literature-extra'
import { isApiError } from '@/request/error'
import type { PaperVersionItem } from '@/types/literature-extra'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StateWrapper from '@/components/common/StateWrapper.vue'

interface Props {
  /** 文献 ID，由父组件（文献详情页）传入 */
  paperId: number
}

interface VersionFormModel {
  versionLabel: string
  venue: string
  /** 日期选择器 value-format 为 YYYY-MM-DD，未选时为空 */
  publishedAt: string | null
  note: string
}

const props = defineProps<Props>()

const items = ref<PaperVersionItem[]>([])
const loading = ref(false)
const errorMessage = ref('')
const formVisible = ref(false)
const submitting = ref(false)
const formErrorMessage = ref('')
const deletingId = ref<number | null>(null)

const form = reactive<VersionFormModel>({
  versionLabel: '',
  venue: '',
  publishedAt: null,
  note: '',
})

const isEmpty = computed(
  () => !loading.value && !errorMessage.value && items.value.length === 0,
)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function resetForm(): void {
  form.versionLabel = ''
  form.venue = ''
  form.publishedAt = null
  form.note = ''
  formErrorMessage.value = ''
}

async function loadVersions(): Promise<void> {
  if (!props.paperId) {
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    items.value = await fetchPaperVersions(props.paperId)
  } catch (error) {
    items.value = []
    errorMessage.value = resolveErrorMessage(error, '版本档案加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function toggleForm(): void {
  formVisible.value = !formVisible.value
  if (!formVisible.value) {
    resetForm()
  }
}

async function handleSubmit(): Promise<void> {
  if (submitting.value) {
    return
  }
  const label = form.versionLabel.trim()
  if (!label) {
    formErrorMessage.value = '请填写版本标识，例如 arXiv v1 或期刊版'
    return
  }
  submitting.value = true
  formErrorMessage.value = ''
  try {
    await createPaperVersion(props.paperId, {
      versionLabel: label,
      venue: form.venue.trim() || null,
      publishedAt: form.publishedAt ?? null,
      note: form.note.trim() || null,
    })
    ElMessage.success('版本档案已新增')
    resetForm()
    formVisible.value = false
    await loadVersions()
  } catch (error) {
    formErrorMessage.value = resolveErrorMessage(error, '新增失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}

async function handleDelete(item: PaperVersionItem): Promise<void> {
  try {
    await ElMessageBox.confirm('删除后该版本记录将不再展示，确认删除？', '删除版本档案', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  deletingId.value = item.id
  try {
    await deletePaperVersion(props.paperId, item.id)
    ElMessage.success('已删除')
    await loadVersions()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除失败，请稍后重试'))
  } finally {
    deletingId.value = null
  }
}

watch(() => props.paperId, loadVersions)
onMounted(loadVersions)
</script>

<template>
  <el-card shadow="never" class="version-panel">
    <template #header>
      <div class="card-header">
        <span class="card-title">版本档案</span>
        <el-button size="small" @click="toggleForm">
          {{ formVisible ? '收起' : '新增版本' }}
        </el-button>
      </div>
    </template>

    <div v-if="formVisible" class="version-form">
      <el-alert
        v-if="formErrorMessage"
        class="form-alert"
        :title="formErrorMessage"
        type="error"
        :closable="false"
        show-icon
      />
      <el-row :gutter="12">
        <el-col :span="8">
          <el-input v-model="form.versionLabel" maxlength="64" placeholder="版本标识，如 arXiv v1" />
        </el-col>
        <el-col :span="8">
          <el-input v-model="form.venue" maxlength="255" placeholder="发表场所（期刊 / 会议）" />
        </el-col>
        <el-col :span="8">
          <el-date-picker
            v-model="form.publishedAt"
            class="full-width"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="发表日期"
          />
        </el-col>
      </el-row>
      <el-input
        v-model="form.note"
        class="note-input"
        maxlength="500"
        placeholder="备注，例如与上一版本的主要差异"
      />
      <div class="form-actions">
        <el-button size="small" @click="toggleForm">取消</el-button>
        <el-button size="small" type="primary" :loading="submitting" @click="handleSubmit">
          保存
        </el-button>
      </div>
    </div>

    <StateWrapper
      :loading="loading"
      :error="errorMessage"
      :empty="isEmpty"
      @retry="loadVersions"
    >
      <template #loading>
        <LoadingSkeleton :rows="4" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadVersions" />
      </template>
      <template #empty>
        <EmptyState
          title="暂无版本档案"
          description="记录预印本、会议版、期刊版等版本，便于区分引用来源"
        />
      </template>

      <ul class="version-list">
        <li v-for="item in items" :key="item.id" class="version-item">
          <div class="version-main">
            <p class="version-label">{{ item.versionLabel }}</p>
            <p class="version-meta">
              <span v-if="item.venue">{{ item.venue }}</span>
              <span v-if="item.publishedAt">· {{ item.publishedAt }}</span>
            </p>
            <p v-if="item.note" class="version-note">{{ item.note }}</p>
          </div>
          <el-button
            link
            type="danger"
            :loading="deletingId === item.id"
            @click="handleDelete(item)"
          >
            删除
          </el-button>
        </li>
      </ul>
    </StateWrapper>
  </el-card>
</template>

<style scoped>
.version-panel {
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

.version-form {
  margin-bottom: var(--space-4);
  padding: var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.form-alert {
  margin-bottom: var(--space-2);
}

.note-input {
  margin-top: var(--space-2);
}

.form-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
  margin-top: var(--space-2);
}

.full-width {
  width: 100%;
}

.version-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.version-item {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.version-main {
  min-width: 0;
}

.version-label {
  margin: 0;
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.version-meta {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.version-note {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}
</style>
