<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { RouteLocationRaw } from 'vue-router'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  approveKnowledge,
  deleteKnowledge,
  fetchKnowledge,
  fetchKnowledgeHistory,
} from '@/api/knowledge'
import { isApiError } from '@/request/error'
import type { KnowledgeItem, KnowledgeSource } from '@/types/knowledge'
import type { CorrectionHistoryItem } from '@/types/correction'
import type { KnowledgeRelation } from '@/types/graph'
import { getPaperGraphRelation } from '@/utils/paperGraph'
import { fetchKnowledgeRelations } from '@/api/graph'
import { knowledgeTypeLabel, sourceTypeLabel } from '@/utils/knowledge'
import StateWrapper from '@/components/common/StateWrapper.vue'
import NavIcon from '@/components/layout/NavIcon.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import KnowledgeFormDialog from '@/components/knowledge/KnowledgeFormDialog.vue'
import CorrectionHistoryDrawer from '@/components/correction/CorrectionHistoryDrawer.vue'
import ReportDialog from '@/components/moderation/ReportDialog.vue'

const route = useRoute()
const router = useRouter()

const knowledgeId = computed(() => Number(route.params.id ?? 0))
const projectId = computed(() => Number(route.query.projectId ?? 0))

const item = ref<KnowledgeItem | null>(null)
const relations = ref<KnowledgeRelation[]>([])
const loading = ref(true)
const errorMessage = ref('')
const approving = ref(false)
const formVisible = ref(false)
const historyVisible = ref(false)
const historyLoading = ref(false)
const historyItems = ref<CorrectionHistoryItem[]>([])
const reportVisible = ref(false)

/** 来源项目由跳转参数带入，直接返回项目知识库列表更符合操作路径 */
const backTarget = computed<RouteLocationRaw>(() =>
  projectId.value > 0
    ? { name: 'project-knowledge', params: { id: projectId.value } }
    : { name: 'knowledge' },
)

const sources = computed<KnowledgeSource[]>(() => item.value?.sources ?? [])
/** 已通过审核的知识才允许被 AI 检索 */
const aiRetrievable = computed(() => item.value?.reviewStatus === 'APPROVED')

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadKnowledge(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    item.value = await fetchKnowledge(knowledgeId.value)
    relations.value = await fetchKnowledgeRelations(knowledgeId.value).catch(() => [])
  } catch (error) {
    item.value = null
    relations.value = []
    errorMessage.value = resolveErrorMessage(error, '知识详情加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

watch(knowledgeId, loadKnowledge, { immediate: true })

function goBack(): void {
  void router.push(backTarget.value)
}

/** 通过：后端把知识推进到已审核，随后进入 AI 检索范围 */
async function handleApprove(): Promise<void> {
  if (approving.value || item.value === null) {
    return
  }
  approving.value = true
  try {
    item.value = await approveKnowledge(item.value.id)
    ElMessage.success('已通过审核，该知识已进入 AI 检索范围')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '审核失败，请稍后重试'))
  } finally {
    approving.value = false
  }
}

/** 编辑：AI 生成结果不合理时，用户直接修改并由后端记录编辑历史 */
function openEdit(): void {
  formVisible.value = true
}

function handleSaved(): void {
  void loadKnowledge()
}

async function handleRemove(): Promise<void> {
  const current = item.value
  if (current === null) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认删除知识「${current.title}」吗？删除后其来源证据一并失效，且不可恢复。`,
      '删除知识',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteKnowledge(current.id)
    ElMessage.success('已删除知识')
    goBack()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除失败，请稍后重试'))
  }
}

/** 来源证据跳转阅读器，pageNumber 为 PDF 物理页序号 */
function openSourcePage(source: KnowledgeSource): void {
  if (source.pageNumber === null) {
    return
  }
  void router.push({
    name: 'literature-read',
    params: { paperId: source.paperId },
    query: { page: String(source.pageNumber) },
  })
}

function relationLabel(relation: KnowledgeRelation): string {
  return (
    relation.relationTypeLabel ||
    getPaperGraphRelation(relation.relationType)?.label ||
    relation.relationType
  )
}

function relationCounterpart(relation: KnowledgeRelation): string {
  return relation.sourceKnowledgeId === knowledgeId.value
    ? relation.targetTitle
    : relation.sourceTitle
}

function openGraph(): void {
  if (!item.value) {
    return
  }
  const paperId = item.value.sources[0]?.paperId ?? 0
  const query = paperId > 0 ? { paperId: String(paperId) } : {}
  if (projectId.value > 0) {
    void router.push({
      name: 'project-graph',
      params: { id: projectId.value },
      query,
    })
    return
  }
  void router.push({ name: 'knowledge-graph', query })
}

function openRelatedKnowledge(relation: KnowledgeRelation): void {
  const targetId =
    relation.sourceKnowledgeId === knowledgeId.value
      ? relation.targetKnowledgeId
      : relation.sourceKnowledgeId
  void router.push({ name: 'knowledge-detail', params: { id: targetId } })
}

/** 更多操作菜单：举报与删除收敛到「…」下拉，避免头部按钮过多 */
function handleMoreCommand(command: string | number | object): void {
  if (command === 'report') {
    reportVisible.value = true
    return
  }
  if (command === 'delete') {
    void handleRemove()
  }
}

async function openHistory(): Promise<void> {
  historyVisible.value = true
  historyLoading.value = true
  historyItems.value = []
  try {
    historyItems.value = await fetchKnowledgeHistory(knowledgeId.value)
  } catch (error) {
    ElMessage.error(isApiError(error) && error.message ? error.message : '编辑历史加载失败')
  } finally {
    historyLoading.value = false
  }
}
</script>

<template>
  <section class="knowledge-detail">
    <header class="page-header">
      <div class="header-main">
        <h2 class="page-title">{{ item?.title ?? '知识详情' }}</h2>
      </div>
      <div v-if="item" class="header-actions">
        <span v-if="aiRetrievable" class="reviewed-pill">
          <NavIcon name="check" :size="14" />
          已审核
        </span>
        <el-button v-else type="success" plain :loading="approving" @click="handleApprove">
          通过
        </el-button>
        <el-button class="action-button" @click="openHistory">
          <NavIcon name="clock" :size="14" />
          编辑历史
        </el-button>
        <el-button class="action-button" type="primary" @click="openEdit">
          <NavIcon name="edit" :size="14" />
          编辑知识
        </el-button>
        <el-dropdown trigger="click" @command="handleMoreCommand">
          <button type="button" class="more-button" title="更多操作">
            <NavIcon name="more" :size="16" />
          </button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="report">
                <span class="menu-item"><NavIcon name="flag" :size="14" />举报</span>
              </el-dropdown-item>
              <el-dropdown-item command="delete" divided>
                <span class="menu-item is-danger"><NavIcon name="trash" :size="14" />删除</span>
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
    </header>

    <StateWrapper
      :loading="loading"
      :error="errorMessage"
      :empty="!loading && !errorMessage && item === null"
      @retry="loadKnowledge"
    >
      <template #loading>
        <LoadingSkeleton :rows="8" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadKnowledge" />
      </template>
      <template #empty>
        <ErrorState message="知识条目不存在或已被删除" @retry="loadKnowledge" />
      </template>

      <template v-if="item">
        <el-card shadow="never" class="detail-card">
          <div class="status-row">
            <el-tag :type="aiRetrievable ? 'success' : 'warning'" size="small" effect="plain">
              {{ aiRetrievable ? 'AI 可检索' : 'AI 不可检索' }}
            </el-tag>
            <el-tag type="info" size="small" effect="plain">
              {{ knowledgeTypeLabel(item.knowledgeType) }}
            </el-tag>
            <span class="meta-text">来源：{{ sourceTypeLabel(item.sourceType) }}</span>
            <span v-if="item.researchField" class="meta-text">研究领域：{{ item.researchField }}</span>
          </div>

          <el-alert
            v-if="item.reviewStatus === 'PENDING'"
            class="review-alert"
            type="warning"
            :closable="false"
            show-icon
            title="待审核，暂不参与 AI 检索"
            description="审核通过后，这条知识才会进入检索范围；在此之前不会出现在 AI 回答的证据中。"
          />
          <el-alert
            v-else-if="item.reviewStatus === 'REJECTED'"
            class="review-alert"
            type="error"
            :closable="false"
            show-icon
            title="该知识已被驳回，不参与 AI 检索"
            :description="item.reviewNote ? `驳回原因：${item.reviewNote}` : '未填写驳回原因'"
          />

          <div class="tag-row">
            <span class="meta-label">标签</span>
            <template v-if="item.tags.length > 0">
              <el-tag v-for="tag in item.tags" :key="tag" size="small" effect="plain">
                {{ tag }}
              </el-tag>
            </template>
            <span v-else class="meta-text">暂无标签</span>
          </div>

          <div class="knowledge-content">{{ item.content }}</div>
        </el-card>

        <el-card shadow="never" class="detail-card">
          <template #header>
            <div class="card-header">
              <span class="card-title">知识关联</span>
              <el-button link type="primary" @click="openGraph">在知识图谱中查看</el-button>
            </div>
          </template>
          <p v-if="relations.length === 0" class="source-empty">
            暂无关联关系；单篇论文知识图谱生成后，重要语义关联会在图谱中展示。
          </p>
          <div v-else class="relation-list">
            <button
              v-for="relation in relations"
              :key="relation.id"
              type="button"
              class="relation-item"
              @click="openRelatedKnowledge(relation)"
            >
              <span class="relation-type">{{ relationLabel(relation) }}</span>
              <span class="relation-title">{{ relationCounterpart(relation) }}</span>
              <span class="relation-arrow">→</span>
            </button>
          </div>
        </el-card>

        <el-card shadow="never" class="detail-card">
          <template #header>
            <div class="card-header">
              <span class="card-title">来源证据</span>
              <span class="meta-text">共 {{ sources.length }} 条，页码为 PDF 物理页序号</span>
            </div>
          </template>

          <el-table v-if="sources.length > 0" :data="sources" row-key="id" stripe>
            <el-table-column label="证据原文" min-width="360">
              <template #default="{ row }">
                {{ row.evidenceText || '该来源未填写证据原文' }}
              </template>
            </el-table-column>
            <el-table-column label="来源文献" width="140">
              <template #default="{ row }">文献 #{{ row.paperId }}</template>
            </el-table-column>
            <el-table-column label="定位原文" width="130">
              <template #default="{ row }">
                <el-button
                  link
                  type="primary"
                  :disabled="row.pageNumber === null"
                  @click="openSourcePage(row)"
                >
                  {{ row.pageNumber === null ? '未标注页码' : `第 ${row.pageNumber} 页` }}
                </el-button>
              </template>
            </el-table-column>
          </el-table>
          <p v-else class="source-empty">
            该知识暂无来源证据；手工录入时可以只填写内容，不挂来源文献与页码。
          </p>
        </el-card>
      </template>
    </StateWrapper>

    <KnowledgeFormDialog
      v-if="item"
      v-model:visible="formVisible"
      :project-id="item.projectId"
      :item="item"
      @saved="handleSaved"
    />

    <CorrectionHistoryDrawer
      v-model:visible="historyVisible"
      title="知识编辑历史"
      empty-text="暂无编辑历史"
      :loading="historyLoading"
      :items="historyItems"
    />

    <ReportDialog
      v-if="item"
      v-model:visible="reportVisible"
      resource-type="KNOWLEDGE"
      :resource-id="item.id"
      :resource-title="item.title"
    />
  </section>
</template>

<style scoped>
.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  margin-bottom: var(--space-5);
}

.header-main {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-1);
  min-width: 0;
}

.page-title {
  margin: 0;
  font-size: var(--font-size-xl);
  color: var(--color-text-primary);
}

.header-actions {
  display: flex;
  flex: none;
  align-items: center;
  gap: var(--space-2);
}

/* 已审核状态的胶囊标识：替换不可点击的「通过」按钮 */
.reviewed-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 6px 12px;
  font-size: 13px;
  color: var(--color-success);
  background-color: var(--el-color-success-light-9);
  border: 1px solid rgba(92, 154, 125, 0.35);
  border-radius: 999px;
}

.action-button {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.more-button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border-strong);
  border-radius: var(--radius-md);
  transition:
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.more-button:hover {
  color: var(--color-text-primary);
  border-color: var(--color-text-secondary);
}

.menu-item {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.menu-item.is-danger {
  color: var(--color-danger);
}

.detail-card {
  margin-bottom: var(--space-4);
  border-radius: var(--radius-lg);
}

.status-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.meta-text {
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.meta-label {
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.review-alert {
  margin-bottom: var(--space-4);
}

.knowledge-content {
  margin: 0;
  padding: var(--space-4);
  max-height: 70vh;
  overflow: auto;
  font-family: var(--font-family-base);
  font-size: var(--font-size-base);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
  white-space: pre-wrap;
  word-break: break-word;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
  /* 长正文默认限高可滚动，右下角可上下拖动调整高度，便于查看全文 */
  resize: vertical;
}

.tag-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.card-header {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-2);
}

.card-title {
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.source-empty {
  margin: 0;
  padding: var(--space-6) var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
  text-align: center;
}

.relation-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.relation-item {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  width: 100%;
  padding: var(--space-2) var(--space-3);
  text-align: left;
  background: transparent;
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  cursor: pointer;
}

.relation-item:hover {
  background-color: var(--color-bg-hover);
  border-color: var(--color-border);
}

.relation-type {
  min-width: 72px;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.relation-title {
  flex: 1;
  min-width: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.relation-arrow {
  color: var(--color-text-tertiary);
}
</style>
