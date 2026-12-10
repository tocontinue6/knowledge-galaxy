<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  correctGlossaryTerm,
  createGlossaryTerm,
  deleteGlossaryTerm,
  fetchGlossary,
  updateGlossaryTerm,
} from '@/api/glossary'
import { fetchProjectPapers } from '@/api/paper'
import { isApiError } from '@/request/error'
import { AGENT_FEATURES } from '@/config/features'
import type { GlossaryHit } from '@/types/assistant'
import type { GlossaryInput, GlossaryItem, GlossaryStatus } from '@/types/glossary'

interface Props {
  /** 会话所属项目；为空表示全局助手，术语表不可用 */
  projectId: number | null
  /** 本次回答中被重述的术语 */
  restated: GlossaryHit[]
}

const props = defineProps<Props>()

const STATUS_OPTIONS: Array<{ value: GlossaryStatus; label: string }> = [
  { value: 'CANDIDATE', label: '候选' },
  { value: 'CONFIRMED', label: '已确认' },
  { value: 'DEPRECATED', label: '已废弃' },
]

const items = ref<GlossaryItem[]>([])
const loading = ref(false)
const keyword = ref('')
const statusFilter = ref<GlossaryStatus | null>(null)
const papers = ref<Array<{ id: number; title: string }>>([])

/** 弹窗模式：新增 / 编辑 / 纠正（纠正只提交覆盖字段并标记已确认） */
const dialogMode = ref<'create' | 'edit' | 'correct'>('create')
const dialogVisible = ref(false)
const saving = ref(false)
const editingId = ref<number | null>(null)
const form = ref({
  term: '',
  aliasesText: '',
  definition: '',
  domain: '',
  status: 'CANDIDATE' as GlossaryStatus,
  sourcePaperId: null as number | null,
  note: '',
})

const canEdit = computed(() => props.projectId !== null)

function statusLabel(status: string): string {
  return STATUS_OPTIONS.find((option) => option.value === status)?.label ?? status
}

function statusTagType(status: string): 'success' | 'warning' | 'info' {
  if (status === 'CONFIRMED') {
    return 'success'
  }
  return status === 'CANDIDATE' ? 'warning' : 'info'
}

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function load(): Promise<void> {
  if (props.projectId === null) {
    items.value = []
    return
  }
  loading.value = true
  try {
    items.value = await fetchGlossary(props.projectId, {
      keyword: keyword.value,
      status: statusFilter.value ?? undefined,
    })
  } catch (error) {
    ElMessage.error(messageOf(error, '术语列表加载失败'))
  } finally {
    loading.value = false
  }
}

async function loadPapers(): Promise<void> {
  if (props.projectId === null || papers.value.length > 0) {
    return
  }
  try {
    const result = await fetchProjectPapers(props.projectId, { pageNum: 1, pageSize: 100 })
    papers.value = result.records.map((item) => ({ id: item.paperId, title: item.title }))
  } catch {
    papers.value = []
  }
}

function resetForm(): void {
  form.value = {
    term: '',
    aliasesText: '',
    definition: '',
    domain: '',
    status: 'CANDIDATE',
    sourcePaperId: null,
    note: '',
  }
}

function openCreate(): void {
  dialogMode.value = 'create'
  editingId.value = null
  resetForm()
  dialogVisible.value = true
  void loadPapers()
}

function openEdit(item: GlossaryItem): void {
  dialogMode.value = 'edit'
  editingId.value = item.id
  form.value = {
    term: item.term,
    aliasesText: item.aliases.join(', '),
    definition: item.definition ?? '',
    domain: item.domain ?? '',
    status: item.status,
    sourcePaperId: item.sourcePaperId,
    note: '',
  }
  dialogVisible.value = true
  void loadPapers()
}

function openCorrect(hit: GlossaryHit): void {
  dialogMode.value = 'correct'
  editingId.value = hit.id
  form.value = {
    term: hit.term,
    aliasesText: (hit.aliases ?? []).join(', '),
    definition: hit.definition ?? '',
    domain: '',
    status: 'CONFIRMED',
    sourcePaperId: null,
    note: '',
  }
  dialogVisible.value = true
}

function payload(): GlossaryInput {
  const aliases = form.value.aliasesText
    .split(/[,，、\n]/)
    .map((alias) => alias.trim())
    .filter((alias) => alias.length > 0)
  return {
    term: form.value.term.trim(),
    aliases,
    definition: form.value.definition.trim() || null,
    domain: form.value.domain.trim() || null,
    status: form.value.status,
    sourcePaperId: form.value.sourcePaperId,
  }
}

async function save(): Promise<void> {
  if (props.projectId === null) {
    return
  }
  if (!form.value.term.trim()) {
    ElMessage.warning('请填写术语')
    return
  }
  saving.value = true
  try {
    if (dialogMode.value === 'correct' && editingId.value !== null) {
      await correctGlossaryTerm(props.projectId, editingId.value, {
        term: form.value.term.trim(),
        aliases: payload().aliases,
        definition: form.value.definition.trim(),
        note: form.value.note.trim() || undefined,
      })
      ElMessage.success('已纠正并回写术语表')
    } else if (dialogMode.value === 'edit' && editingId.value !== null) {
      await updateGlossaryTerm(props.projectId, editingId.value, payload())
      ElMessage.success('术语已更新')
    } else {
      await createGlossaryTerm(props.projectId, payload())
      ElMessage.success('术语已新增')
    }
    dialogVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(messageOf(error, '保存失败'))
  } finally {
    saving.value = false
  }
}

async function remove(item: GlossaryItem): Promise<void> {
  if (props.projectId === null) {
    return
  }
  try {
    await ElMessageBox.confirm(`删除术语「${item.term}」后不再参与重述，且不可恢复。`, '删除术语', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await deleteGlossaryTerm(props.projectId, item.id)
    ElMessage.success('已删除术语')
    await load()
  } catch (error) {
    ElMessage.error(messageOf(error, '删除失败'))
  }
}

watch(
  () => props.projectId,
  () => {
    papers.value = []
    void load()
  },
  { immediate: true },
)

watch([keyword, statusFilter], () => {
  void load()
})
</script>

<template>
  <section class="glossary-panel" :data-feature="AGENT_FEATURES.glossaryPanel">
    <p v-if="!canEdit" class="glossary-hint">当前会话未绑定项目，术语表不可用。</p>
    <template v-else>
      <div v-if="restated.length > 0" class="restated-block">
        <p class="restated-title">本次回答重述的术语</p>
        <div v-for="hit in restated" :key="hit.id" class="restated-item">
          <div class="restated-head">
            <span class="restated-term">{{ hit.term }}</span>
            <button type="button" class="link-button" @click="openCorrect(hit)">纠正</button>
          </div>
          <p class="restated-def">{{ hit.definition || '暂无释义' }}</p>
          <p class="restated-meta">命中：{{ hit.matchedText }}</p>
        </div>
      </div>

      <div class="glossary-toolbar">
        <el-input v-model="keyword" size="small" clearable placeholder="搜索术语或释义" />
        <el-select v-model="statusFilter" size="small" clearable placeholder="全部状态">
          <el-option
            v-for="option in STATUS_OPTIONS"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
        <el-button size="small" type="primary" @click="openCreate">新增</el-button>
      </div>

      <p v-if="loading" class="glossary-hint">加载中…</p>
      <p v-else-if="items.length === 0" class="glossary-hint">
        暂无术语，新增后可参与提问重述与翻译一致性约束。
      </p>
      <ul v-else class="glossary-list">
        <li v-for="item in items" :key="item.id" class="glossary-item">
          <div class="item-head">
            <span class="item-term">{{ item.term }}</span>
            <el-tag size="small" :type="statusTagType(item.status)">
              {{ statusLabel(item.status) }}
            </el-tag>
            <span class="item-actions">
              <button type="button" class="link-button" @click="openEdit(item)">编辑</button>
              <button type="button" class="link-button link-button--danger" @click="remove(item)">
                删除
              </button>
            </span>
          </div>
          <p v-if="item.aliases.length > 0" class="item-aliases">别名：{{ item.aliases.join('、') }}</p>
          <p class="item-def">{{ item.definition || '暂无释义' }}</p>
          <p v-if="item.sourcePaperTitle || item.sourcePaperId" class="item-source">
            来源：{{ item.sourcePaperTitle || `文献 #${item.sourcePaperId}` }}
          </p>
        </li>
      </ul>
    </template>

    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'correct' ? '纠正术语' : dialogMode === 'edit' ? '编辑术语' : '新增术语'"
      width="480px"
      :close-on-click-modal="false"
    >
      <el-form label-width="76px">
        <el-form-item label="术语" required>
          <el-input v-model="form.term" maxlength="128" placeholder="如：检索增强生成" />
        </el-form-item>
        <el-form-item label="别名">
          <el-input
            v-model="form.aliasesText"
            placeholder="用逗号分隔，如：RAG, Retrieval-Augmented Generation"
          />
        </el-form-item>
        <el-form-item label="释义">
          <el-input v-model="form.definition" type="textarea" :rows="3" maxlength="2000" />
        </el-form-item>
        <template v-if="dialogMode !== 'correct'">
          <el-form-item label="领域">
            <el-input v-model="form.domain" maxlength="64" placeholder="如：自然语言处理" />
          </el-form-item>
          <el-form-item label="状态">
            <el-select v-model="form.status">
              <el-option
                v-for="option in STATUS_OPTIONS"
                :key="option.value"
                :label="option.label"
                :value="option.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="来源文献">
            <el-select v-model="form.sourcePaperId" clearable filterable placeholder="可选">
              <el-option
                v-for="paper in papers"
                :key="paper.id"
                :label="paper.title"
                :value="paper.id"
              />
            </el-select>
          </el-form-item>
        </template>
        <el-form-item v-else label="纠正说明">
          <el-input v-model="form.note" maxlength="500" placeholder="可选，记录纠正原因" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.glossary-panel {
  display: flex;
  flex-direction: column;
  min-height: 0;
  height: 100%;
}

.glossary-hint {
  margin: 0;
  padding: var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.restated-block {
  padding: var(--space-3);
  background-color: var(--color-bg-page);
  border-bottom: 1px solid var(--color-border);
}

.restated-title {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-secondary);
}

.restated-item + .restated-item {
  margin-top: var(--space-2);
}

.restated-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.restated-term {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.restated-def {
  margin: 2px 0 0;
  font-size: var(--font-size-xs);
  line-height: 1.5;
  color: var(--color-text-secondary);
}

.restated-meta {
  margin: 2px 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.glossary-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.glossary-toolbar :deep(.el-input),
.glossary-toolbar :deep(.el-select) {
  flex: 1;
  min-width: 96px;
}

.glossary-list {
  flex: 1;
  min-height: 0;
  margin: 0;
  padding: var(--space-2);
  overflow-y: auto;
  list-style: none;
}

.glossary-item {
  padding: var(--space-2);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.glossary-item + .glossary-item {
  margin-top: var(--space-2);
}

.item-head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.item-term {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.item-actions {
  display: flex;
  gap: var(--space-2);
  margin-left: auto;
}

.item-aliases,
.item-source {
  margin: 2px 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.item-def {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
}

.link-button {
  padding: 0;
  font-size: var(--font-size-xs);
  color: var(--color-primary);
  cursor: pointer;
  background: none;
  border: none;
}

.link-button--danger {
  color: var(--color-danger);
}
</style>
