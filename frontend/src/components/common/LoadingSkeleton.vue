<script setup lang="ts">
withDefaults(defineProps<{ rows?: number }>(), {
  rows: 4,
})
</script>

<template>
  <div class="loading-skeleton">
    <el-skeleton :rows="rows" animated />
  </div>
</template>

<style scoped>
.loading-skeleton {
  padding: var(--space-6);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.loading-skeleton :deep(.el-skeleton) {
  --el-skeleton-color: var(--color-bg-subtle);
  --el-skeleton-to-color: var(--color-bg-hover);
}
</style>
