<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { fetchDiscoverGroups, fetchMyGroups } from '@/api/collab'
import { isApiError } from '@/request/error'
import { usePagination } from '@/composables/usePagination'
import type { ResearchGroup } from '@/types/collab'
import { formatDateTime } from '@/utils/format'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import GroupFormDialog from './components/GroupFormDialog.vue'
import GroupApplicationDialog from './components/GroupApplicationDialog.vue'

const router = useRouter()

const activeTab = ref('discover')
const records = ref<ResearchGroup[]>([])
const loading = ref(true)
const errorMessage = ref('')
const keyword = ref('')
const formVisible = ref(false)
const applicationVisible = ref(false)
const applicationGroup = ref<ResearchGroup | null>(null)

const { pageNum, pageSize, total, applyPage } = usePagination(12)

const isEmpty = computed(() => !loading.value && !errorMessage.value && records.value.length === 0)
const hasKeyword = computed(() => keyword.value.trim() !== '')

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadGroups(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const result =
      activeTab.value === 'discover'
        ? await fetchDiscoverGroups({
            keyword: keyword.value,
            pageNum: pageNum.value,
            pageSize: pageSize.value,
          })
        : await fetchMyGroups({ pageNum: pageNum.value, pageSize: pageSize.value })
    records.value = result.records
    applyPage(result)
  } catch (error) {
    records.value = []
    errorMessage.value = resolveErrorMessage(error, '小组列表加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

/** 关键字防抖 300ms，避免每次输入都请求 */
let keywordTimer = 0
watch(keyword, () => {
  window.clearTimeout(keywordTimer)
  keywordTimer = window.setTimeout(() => {
    pageNum.value = 1
    void loadGroups()
  }, 300)
})

watch(activeTab, () => {
  pageNum.value = 1
  void loadGroups()
})

onMounted(loadGroups)
onBeforeUnmount(() => window.clearTimeout(keywordTimer))

function handlePageChange(value: number): void {
  if (value === pageNum.value) {
    return
  }
  pageNum.value = value
  void loadGroups()
}

function handleSizeChange(value: number): void {
  pageSize.value = value
  pageNum.value = 1
  void loadGroups()
}

function openDetail(group: ResearchGroup): void {
  void router.push(`/groups/${group.id}`)
}

function openCreate(): void {
  formVisible.value = true
}

function openApplication(group: ResearchGroup): void {
  applicationGroup.value = group
  applicationVisible.value = true
}

/** 申请提交后刷新列表，让「已提交申请」状态与后端保持一致 */
function handleApplied(): void {
  void loadGroups()
}

/** 新建成功后切到「我的小组」，页签监听负责重新拉取列表 */
function handleCreated(): void {
  if (activeTab.value === 'mine') {
    pageNum.value = 1
    void loadGroups()
    return
  }
  activeTab.value = 'mine'
}
</script>

<template>
  <section class="group-discover">
    <header class="page-header">
      <div>
        <h2 class="page-title">科研小组</h2>
        <p class="page-desc">
          加入导师带领的科研小组，共享文献、参与讨论；公开小组可直接申请，通过后即可进入组内交流。
        </p>
      </div>
      <el-button type="primary" @click="openCreate">新建小组</el-button>
    </header>

    <el-card shadow="never" class="list-card">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="发现小组" name="discover" />
        <el-tab-pane label="我的小组" name="mine" />
      </el-tabs>

      <div v-if="activeTab === 'discover'" class="toolbar">
        <el-input
          v-model="keyword"
          class="toolbar-search"
          placeholder="搜索小组名称、简介或研究领域"
          clearable
        />
      </div>

      <StateWrapper :loading="loading" :error="errorMessage" :empty="isEmpty" @retry="loadGroups">
        <template #loading>
          <LoadingSkeleton :rows="6" />
        </template>
        <template #error>
          <ErrorState :message="errorMessage" @retry="loadGroups" />
        </template>
        <template #empty>
          <EmptyState
            :title="
              activeTab === 'mine'
                ? '你还没有加入任何小组'
                : hasKeyword
                  ? '没有匹配的小组'
                  : '暂无公开小组'
            "
            :description="
              activeTab === 'mine'
                ? '可在「发现小组」中申请加入，或由认证导师创建新小组'
                : hasKeyword
                  ? '换个关键词试试，或清空搜索条件'
                  : '待有导师创建公开小组后即可在此申请加入'
            "
          />
        </template>

        <div class="group-grid">
          <article v-for="group in records" :key="group.id" class="group-card">
            <div class="group-card__head">
              <h3 class="group-card__name">{{ group.name }}</h3>
              <el-tag v-if="group.visibility === 'PRIVATE'" type="info" size="small">私密</el-tag>
              <el-tag v-else type="success" size="small">公开</el-tag>
            </div>
            <p class="group-card__meta">
              导师：{{ group.mentorName || '未填写' }} · {{ group.memberCount }}/{{ group.maxMembers }} 人
            </p>
            <p class="group-card__desc">{{ group.description || '该小组暂未填写简介' }}</p>
            <div v-if="group.keywords.length > 0" class="group-card__tags">
              <el-tag v-for="word in group.keywords" :key="word" size="small" type="info">
                {{ word }}
              </el-tag>
            </div>
            <p class="group-card__foot">
              <span>{{ group.recruitStatus === 'OPEN' ? '招募中' : '已停止招募' }}</span>
              <span>{{ formatDateTime(group.updatedAt) }}</span>
            </p>
            <div class="group-card__actions">
              <el-button size="small" @click="openDetail(group)">查看详情</el-button>
              <el-tag v-if="group.myRole !== 'NONE'" size="small" type="info">已加入</el-tag>
              <el-button
                v-else-if="group.visibility === 'PUBLIC'"
                size="small"
                @click="openApplication(group)"
              >
                申请加入
              </el-button>
            </div>
          </article>
        </div>
      </StateWrapper>

      <div v-if="total > 0" class="pager">
        <el-pagination
          :current-page="pageNum"
          :page-size="pageSize"
          :total="total"
          :page-sizes="[12, 24, 48]"
          layout="total, sizes, prev, pager, next"
          background
          @current-change="handlePageChange"
          @size-change="handleSizeChange"
        />
      </div>
    </el-card>

    <GroupFormDialog v-model:visible="formVisible" :group="null" @saved="handleCreated" />
    <GroupApplicationDialog
      v-model:visible="applicationVisible"
      :group="applicationGroup"
      @submitted="handleApplied"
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

.page-title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-xl);
  color: var(--color-text-primary);
}

.page-desc {
  margin: 0;
  max-width: 720px;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.list-card {
  border-radius: var(--radius-lg);
}

.toolbar {
  display: flex;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.toolbar-search {
  width: 320px;
}

.group-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
  gap: var(--space-4);
}

.group-card {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  transition: border-color var(--duration-fast) var(--ease-standard);
}

.group-card:hover {
  border-color: var(--color-border-strong);
}

.group-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.group-card__name {
  margin: 0;
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.group-card__meta {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.group-card__desc {
  margin: 0;
  min-height: 42px;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.group-card__tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

.group-card__foot {
  display: flex;
  justify-content: space-between;
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.group-card__actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-2);
  padding-top: var(--space-2);
  border-top: 1px solid var(--color-border);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-4);
}
</style>
