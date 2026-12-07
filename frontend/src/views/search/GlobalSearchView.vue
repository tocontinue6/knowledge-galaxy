<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchGlobalSearch } from '@/api/search'
import { isApiError } from '@/request/error'
import type { SearchGroup, SearchItem } from '@/types/search'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import StateWrapper from '@/components/common/StateWrapper.vue'

/** 每类结果的展示条数，与后端 limit 上限 20 对齐 */
const LIMIT_OPTIONS = [5, 10, 20]

const route = useRoute()
const router = useRouter()

const keyword = ref('')
const limit = ref(5)
const groups = ref<SearchGroup[]>([])
const loading = ref(false)
const errorMessage = ref('')
/** 最近一次真正提交的关键词，用于区分"未搜索"与"搜索无结果" */
const searchedKeyword = ref('')

const totalCount = computed(() =>
  groups.value.reduce((sum, group) => sum + group.items.length, 0),
)

const isEmpty = computed(
  () => !loading.value && !errorMessage.value && groups.value.length === 0,
)

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadResults(): Promise<void> {
  const trimmed = searchedKeyword.value
  if (!trimmed) {
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchGlobalSearch(trimmed, limit.value)
    groups.value = result.groups
  } catch (error) {
    groups.value = []
    errorMessage.value = resolveErrorMessage(error, '搜索失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function handleSearch(): void {
  const trimmed = keyword.value.trim()
  if (!trimmed) {
    ElMessage.warning('请输入搜索关键词')
    return
  }
  searchedKeyword.value = trimmed
  void loadResults()
}

function handleLimitChange(): void {
  if (searchedKeyword.value) {
    void loadResults()
  }
}

function goTo(item: SearchItem): void {
  if (!item.route) {
    return
  }
  void router.push(item.route)
}

onMounted(() => {
  const initial = route.query.keyword
  if (typeof initial === 'string' && initial.trim()) {
    keyword.value = initial.trim()
    handleSearch()
  }
})
</script>

<template>
  <section class="global-search">
    <header class="page-header">
      <h2 class="page-title">全局搜索</h2>
      <p class="page-desc">
        一次检索项目、文献、知识、科研空白、想法、数据集、模型、实验、成果与小组；结果只包含你有权限的内容。
      </p>
    </header>

    <el-card shadow="never" class="search-card">
      <div class="search-bar">
        <el-input
          v-model="keyword"
          class="search-input"
          placeholder="输入关键词，例如：知识图谱、对比学习、研究综述"
          clearable
          @keyup.enter="handleSearch"
        />
        <el-select v-model="limit" class="search-limit" @change="handleLimitChange">
          <el-option
            v-for="option in LIMIT_OPTIONS"
            :key="option"
            :label="`每类 ${option} 条`"
            :value="option"
          />
        </el-select>
        <el-button type="primary" :loading="loading" @click="handleSearch">搜索</el-button>
      </div>
      <p v-if="searchedKeyword && !loading && !errorMessage" class="search-summary">
        关键词「{{ searchedKeyword }}」共命中 {{ totalCount }} 条，分 {{ groups.length }} 类
      </p>
    </el-card>

    <StateWrapper :loading="loading" :error="errorMessage" :empty="isEmpty" @retry="loadResults">
      <template #loading>
        <LoadingSkeleton :rows="8" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadResults" />
      </template>
      <template #empty>
        <EmptyState
          :title="searchedKeyword ? '未找到匹配内容' : '还没有搜索'"
          :description="
            searchedKeyword
              ? `没有与「${searchedKeyword}」匹配的结果，可尝试更短的关键词`
              : '输入关键词后按回车，或点击搜索按钮开始检索'
          "
        />
      </template>

      <div class="group-grid">
        <el-card v-for="group in groups" :key="group.type" shadow="never" class="group-card">
          <template #header>
            <div class="group-header">
              <span class="group-title">{{ group.label }}</span>
              <span class="group-count">{{ group.items.length }} 条</span>
            </div>
          </template>
          <ul class="result-list">
            <li v-for="item in group.items" :key="`${group.type}-${item.id}`" class="result-item">
              <button type="button" class="result-button" @click="goTo(item)">
                <span class="result-title">{{ item.title || `#${item.id}` }}</span>
                <span v-if="item.subtitle" class="result-subtitle">{{ item.subtitle }}</span>
              </button>
            </li>
          </ul>
        </el-card>
      </div>
    </StateWrapper>
  </section>
</template>

<style scoped>
.global-search {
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

.search-card {
  border-radius: var(--radius-lg);
}

.search-bar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.search-input {
  flex: 1;
}

.search-limit {
  width: 130px;
  flex: none;
}

.search-summary {
  margin: var(--space-3) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.group-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: var(--space-4);
}

.group-card {
  border-radius: var(--radius-lg);
}

.group-header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-2);
}

.group-title {
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.group-count {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.result-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin: 0;
  padding: 0;
  list-style: none;
}

.result-button {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  width: 100%;
  padding: var(--space-2) var(--space-3);
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background-color: transparent;
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.result-button:hover {
  background-color: var(--color-bg-hover);
  border-color: var(--color-border);
}

.result-title {
  font-size: var(--font-size-base);
  color: var(--color-text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.result-subtitle {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
