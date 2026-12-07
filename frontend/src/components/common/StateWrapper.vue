<script setup lang="ts">
import EmptyState from './EmptyState.vue'
import ErrorState from './ErrorState.vue'
import LoadingSkeleton from './LoadingSkeleton.vue'

interface Props {
  /** 加载中，展示骨架 */
  loading?: boolean
  /** 错误文案，非空即展示错误态 */
  error?: string
  /** 无数据，展示空态 */
  empty?: boolean
}

defineProps<Props>()

const emit = defineEmits<{ retry: [] }>()
</script>

<template>
  <div class="state-wrapper">
    <slot v-if="loading" name="loading">
      <LoadingSkeleton />
    </slot>
    <slot v-else-if="error" name="error">
      <ErrorState :message="error" @retry="emit('retry')" />
    </slot>
    <slot v-else-if="empty" name="empty">
      <EmptyState />
    </slot>
    <slot v-else />
  </div>
</template>

<style scoped>
.state-wrapper {
  width: 100%;
}
</style>
