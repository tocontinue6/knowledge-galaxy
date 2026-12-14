<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterView, useRoute } from 'vue-router'
import { fetchProject } from '@/api/project'
import { isApiError } from '@/request/error'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import ErrorState from '@/components/common/ErrorState.vue'

const route = useRoute()

const loading = ref(true)
const errorMessage = ref('')
const stageRef = ref<HTMLElement | null>(null)

const projectId = computed(() => Number(route.params.id ?? 0))
const pageTitle = computed(() => route.meta.title)

/** 进入项目工作台先校验归属，页面本身不带项目左栏 */
async function loadProject(): Promise<void> {
  if (!Number.isFinite(projectId.value) || projectId.value <= 0) {
    errorMessage.value = '项目编号不合法'
    loading.value = false
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    await fetchProject(projectId.value)
  } catch (error) {
    errorMessage.value = isApiError(error) && error.message ? error.message : '项目加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

watch(projectId, loadProject, { immediate: true })

/** 切换项目内页面时回到内容区顶部 */
watch(
  () => route.path,
  () => {
    stageRef.value?.scrollTo({ top: 0 })
  },
)
</script>

<template>
  <div class="project-layout">
    <div ref="stageRef" class="project-stage">
      <div v-if="loading" class="project-content">
        <LoadingSkeleton :rows="4" />
      </div>
      <div v-else-if="errorMessage" class="project-content">
        <ErrorState :message="errorMessage" @retry="loadProject" />
      </div>
      <main v-else class="project-content" :aria-label="pageTitle">
        <RouterView />
      </main>
    </div>
  </div>
</template>

<style scoped>
.project-layout {
  display: flex;
  flex-direction: column;
  height: 100%;
  overflow: hidden;
  background-color: var(--color-bg-page);
}

.project-stage {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow-y: auto;
  overflow-x: hidden;
}

.project-content {
  flex: 1;
  min-height: 0;
  padding: var(--layout-content-padding);
}

/* 窄屏收紧内容留白 */
@media (max-width: 1000px) {
  .project-content {
    padding: var(--space-5);
  }
}
</style>
