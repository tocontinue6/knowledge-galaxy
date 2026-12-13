<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { fetchKnowledgeGraphViews } from '@/api/graph'
import { isApiError } from '@/request/error'
import {
  DEFAULT_GRAPH_VIEW,
  GRAPH_VIEWS,
  isGraphViewKey,
  type GraphViewKey,
} from './graphViews'

/**
 * 节点所属图谱与跨图谱入口：归属来自后端视图查询，
 * 跳转复用同一实体 ID，并由目标视图的 query.node 自动定位。
 */
const props = defineProps<{
  knowledgeId: number
  currentView: GraphViewKey
}>()

const router = useRouter()

/** 同一实体的所属图谱短时间内不重复请求；数据变更后 60 秒自动失效 */
const VIEW_CACHE_TTL_MS = 60_000
const viewsCache = new Map<number, { keys: GraphViewKey[]; at: number }>()

const viewKeys = ref<GraphViewKey[]>([])
const loading = ref(false)
const errorMessage = ref('')
let request = 0

const views = computed(() =>
  GRAPH_VIEWS.filter((view) => viewKeys.value.includes(view.key)),
)
const otherViews = computed(() =>
  views.value.filter((view) => view.key !== props.currentView),
)

watch(
  () => props.knowledgeId,
  async (id) => {
    const current = ++request
    viewKeys.value = []
    errorMessage.value = ''
    if (!id) {
      loading.value = false
      return
    }
    const cached = viewsCache.get(id)
    if (cached && Date.now() - cached.at < VIEW_CACHE_TTL_MS) {
      viewKeys.value = cached.keys
      loading.value = false
      return
    }
    loading.value = true
    try {
      const result = await fetchKnowledgeGraphViews(id)
      if (current !== request) {
        return
      }
      const keys = result.filter(isGraphViewKey)
      viewKeys.value = keys
      viewsCache.set(id, { keys, at: Date.now() })
    } catch (error) {
      if (current === request) {
        errorMessage.value =
          isApiError(error) && error.message ? error.message : '所属图谱加载失败'
      }
    } finally {
      if (current === request) {
        loading.value = false
      }
    }
  },
  { immediate: true },
)

function openView(view: GraphViewKey): void {
  void router.push({
    query: {
      view: view === DEFAULT_GRAPH_VIEW ? undefined : view,
      node: String(props.knowledgeId),
    },
  })
}
</script>

<template>
  <div class="graph-views">
    <p class="graph-views-title">所属图谱</p>
    <p v-if="loading" class="graph-views-hint">正在加载所属图谱…</p>
    <p v-else-if="errorMessage" class="graph-views-hint">{{ errorMessage }}</p>
    <p v-else-if="views.length === 0" class="graph-views-hint">暂无已发布图谱归属</p>
    <template v-else>
      <div class="graph-view-chips">
        <span
          v-for="view in views"
          :key="view.key"
          class="graph-view-chip"
          :class="{ 'is-current': view.key === currentView }"
        >
          {{ view.label }}<template v-if="view.key === currentView"> · 当前视图</template>
        </span>
      </div>
      <div v-if="otherViews.length" class="graph-view-links">
        <button
          v-for="view in otherViews"
          :key="view.key"
          type="button"
          class="graph-view-link"
          @click="openView(view.key)"
        >
          在{{ view.label }}中查看
        </button>
      </div>
    </template>
  </div>
</template>

<style scoped>
.graph-views {
  margin-top: var(--space-4);
}

.graph-views-title {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.graph-views-hint {
  margin: 0;
  font-size: var(--font-size-base);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.graph-view-chips {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

.graph-view-chip {
  padding: 2px var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.graph-view-chip.is-current {
  color: var(--color-primary);
  border-color: var(--color-primary);
}

.graph-view-links {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-top: var(--space-2);
}

.graph-view-link {
  padding: 0;
  font-size: var(--font-size-sm);
  color: var(--color-primary);
  background: transparent;
  border: none;
  cursor: pointer;
}

.graph-view-link:hover {
  text-decoration: underline;
}
</style>
