<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { fetchPublicAchievements, fetchPublicGroups } from '@/api/search'
import { isApiError } from '@/request/error'
import { usePagination } from '@/composables/usePagination'
import type { PublicAchievementItem, PublicGroupItem } from '@/types/search'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StateWrapper from '@/components/common/StateWrapper.vue'

type TabName = 'achievements' | 'groups'

/** 枚举中文文案集中维护，未知值原样展示 */
const ACHIEVEMENT_TYPE_LABELS: Record<string, string> = {
  PAPER: '论文',
  PATENT: '专利',
  AWARD: '奖项',
  SOFTWARE: '软件',
  OTHER: '其他',
}
const ACHIEVEMENT_STATUS_LABELS: Record<string, string> = {
  IN_PROGRESS: '进行中',
  COMPLETED: '已完成',
}
const RECRUIT_STATUS_LABELS: Record<string, string> = {
  OPEN: '招募中',
  CLOSED: '已关闭',
  PAUSED: '已暂停',
}

const route = useRoute()
const activeTab = ref<TabName>('achievements')

const achievementRows = ref<PublicAchievementItem[]>([])
const achievementKeyword = ref('')
const achievementLoading = ref(false)
const achievementError = ref('')
const achievementLoaded = ref(false)
const achievementPage = usePagination(10)

const groupRows = ref<PublicGroupItem[]>([])
const groupKeyword = ref('')
const groupLoading = ref(false)
const groupError = ref('')
const groupLoaded = ref(false)
const groupPage = usePagination(10)

const achievementEmpty = computed(
  () =>
    !achievementLoading.value &&
    !achievementError.value &&
    achievementLoaded.value &&
    achievementRows.value.length === 0,
)

const groupEmpty = computed(
  () =>
    !groupLoading.value && !groupError.value && groupLoaded.value && groupRows.value.length === 0,
)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function labelOf(dict: Record<string, string>, code: string | null): string {
  if (!code) {
    return '—'
  }
  return dict[code] ?? code
}

async function loadAchievements(): Promise<void> {
  achievementLoading.value = true
  achievementError.value = ''
  try {
    const result = await fetchPublicAchievements({
      keyword: achievementKeyword.value,
      pageNum: achievementPage.pageNum.value,
      pageSize: achievementPage.pageSize.value,
    })
    achievementRows.value = result.records
    achievementPage.applyPage(result)
    achievementLoaded.value = true
  } catch (error) {
    achievementRows.value = []
    achievementError.value = resolveErrorMessage(error, '公开成果加载失败，请稍后重试')
  } finally {
    achievementLoading.value = false
  }
}

async function loadGroups(): Promise<void> {
  groupLoading.value = true
  groupError.value = ''
  try {
    const result = await fetchPublicGroups({
      keyword: groupKeyword.value,
      pageNum: groupPage.pageNum.value,
      pageSize: groupPage.pageSize.value,
    })
    groupRows.value = result.records
    groupPage.applyPage(result)
    groupLoaded.value = true
  } catch (error) {
    groupRows.value = []
    groupError.value = resolveErrorMessage(error, '公开小组加载失败，请稍后重试')
  } finally {
    groupLoading.value = false
  }
}

/** 关键词防抖 300ms，避免每次输入都请求 */
let achievementTimer = 0
let groupTimer = 0
watch(achievementKeyword, () => {
  window.clearTimeout(achievementTimer)
  achievementTimer = window.setTimeout(() => {
    achievementPage.pageNum.value = 1
    void loadAchievements()
  }, 300)
})

watch(groupKeyword, () => {
  window.clearTimeout(groupTimer)
  groupTimer = window.setTimeout(() => {
    groupPage.pageNum.value = 1
    void loadGroups()
  }, 300)
})

/** 页签切换时按需加载，避免进入页面就发两次请求 */
watch(activeTab, (tab) => {
  if (tab === 'achievements' && !achievementLoaded.value) {
    void loadAchievements()
  }
  if (tab === 'groups' && !groupLoaded.value) {
    void loadGroups()
  }
})

function handleAchievementPageChange(value: number): void {
  if (value === achievementPage.pageNum.value) {
    return
  }
  achievementPage.pageNum.value = value
  void loadAchievements()
}

function handleGroupPageChange(value: number): void {
  if (value === groupPage.pageNum.value) {
    return
  }
  groupPage.pageNum.value = value
  void loadGroups()
}

onMounted(() => {
  // 支持 /explore?tab=groups 直达小组页签，首次进入只加载当前页签的数据
  if (route.query.tab === 'groups') {
    activeTab.value = 'groups'
    void loadGroups()
    return
  }
  void loadAchievements()
})

onBeforeUnmount(() => {
  window.clearTimeout(achievementTimer)
  window.clearTimeout(groupTimer)
})
</script>

<template>
  <section class="public-resources">
    <header class="page-header">
      <h2 class="page-title">公开资源</h2>
      <p class="page-desc">浏览他人公开的科研成果与科研小组，仅展示作者主动公开的内容。</p>
    </header>

    <el-card shadow="never" class="tabs-card">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="公开成果" name="achievements">
          <div class="toolbar">
            <el-input
              v-model="achievementKeyword"
              class="toolbar-search"
              placeholder="搜索成果标题、发表场所或说明"
              clearable
            />
            <span class="toolbar-hint">共 {{ achievementPage.total.value }} 条公开成果</span>
          </div>

          <StateWrapper
            :loading="achievementLoading"
            :error="achievementError"
            :empty="achievementEmpty"
            @retry="loadAchievements"
          >
            <template #loading>
              <LoadingSkeleton :rows="6" />
            </template>
            <template #error>
              <ErrorState :message="achievementError" @retry="loadAchievements" />
            </template>
            <template #empty>
              <EmptyState title="暂无公开成果" description="当他人把成果设为公开后，会出现在这里" />
            </template>

            <ul class="resource-list">
              <li v-for="item in achievementRows" :key="item.id" class="resource-item">
                <div class="resource-head">
                  <span class="resource-title">{{ item.title }}</span>
                  <el-tag size="small" effect="light">
                    {{ labelOf(ACHIEVEMENT_TYPE_LABELS, item.achievementType) }}
                  </el-tag>
                </div>
                <p class="resource-meta">
                  <span>{{ labelOf(ACHIEVEMENT_STATUS_LABELS, item.status) }}</span>
                  <span v-if="item.venue">· {{ item.venue }}</span>
                  <span v-if="item.achievedAt">· {{ item.achievedAt }}</span>
                </p>
                <p v-if="item.description" class="resource-desc">{{ item.description }}</p>
              </li>
            </ul>
          </StateWrapper>

          <div v-if="achievementPage.total.value > 0" class="pager">
            <el-pagination
              :current-page="achievementPage.pageNum.value"
              :page-size="achievementPage.pageSize.value"
              :total="achievementPage.total.value"
              layout="total, prev, pager, next"
              background
              @current-change="handleAchievementPageChange"
            />
          </div>
        </el-tab-pane>

        <el-tab-pane label="科研小组" name="groups">
          <div class="toolbar">
            <el-input
              v-model="groupKeyword"
              class="toolbar-search"
              placeholder="搜索小组名称、研究领域或简介"
              clearable
            />
            <span class="toolbar-hint">共 {{ groupPage.total.value }} 个公开小组</span>
          </div>

          <StateWrapper
            :loading="groupLoading"
            :error="groupError"
            :empty="groupEmpty"
            @retry="loadGroups"
          >
            <template #loading>
              <LoadingSkeleton :rows="6" />
            </template>
            <template #error>
              <ErrorState :message="groupError" @retry="loadGroups" />
            </template>
            <template #empty>
              <EmptyState title="暂无公开小组" description="当导师把小组设为公开且处于启用状态时会出现在这里" />
            </template>

            <ul class="resource-list">
              <li v-for="item in groupRows" :key="item.id" class="resource-item">
                <div class="resource-head">
                  <span class="resource-title">{{ item.name }}</span>
                  <el-tag size="small" effect="light">
                    {{ labelOf(RECRUIT_STATUS_LABELS, item.recruitStatus) }}
                  </el-tag>
                </div>
                <p class="resource-meta">
                  <span>导师：{{ item.mentorName || '—' }}</span>
                  <span v-if="item.researchFields">· {{ item.researchFields }}</span>
                  <span v-if="item.maxMembers">
                    · 成员 {{ item.recruitCount ?? 0 }}/{{ item.maxMembers }}
                  </span>
                </p>
                <p v-if="item.description" class="resource-desc">{{ item.description }}</p>
                <p v-if="item.keywords.length > 0" class="resource-tags">
                  <el-tag
                    v-for="keywordItem in item.keywords"
                    :key="keywordItem"
                    size="small"
                    type="info"
                    effect="plain"
                  >
                    {{ keywordItem }}
                  </el-tag>
                </p>
              </li>
            </ul>
          </StateWrapper>

          <div v-if="groupPage.total.value > 0" class="pager">
            <el-pagination
              :current-page="groupPage.pageNum.value"
              :page-size="groupPage.pageSize.value"
              :total="groupPage.total.value"
              layout="total, prev, pager, next"
              background
              @current-change="handleGroupPageChange"
            />
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </section>
</template>

<style scoped>
.public-resources {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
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

.tabs-card {
  border-radius: var(--radius-lg);
}

.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.toolbar-search {
  width: 320px;
}

.toolbar-hint {
  margin-left: auto;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.resource-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  margin: 0;
  padding: 0;
  list-style: none;
}

.resource-item {
  padding: var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.resource-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.resource-title {
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.resource-meta {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.resource-desc {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.resource-tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
  margin: var(--space-2) 0 0;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-4);
}
</style>
