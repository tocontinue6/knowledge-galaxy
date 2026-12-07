<script setup lang="ts">
withDefaults(defineProps<{ message?: string }>(), {
  message: '数据加载失败，请稍后重试',
})

const emit = defineEmits<{ retry: [] }>()
</script>

<template>
  <div class="error-state">
    <p class="error-title">加载失败</p>
    <p class="error-desc">{{ message }}</p>
    <el-button type="primary" plain size="small" @click="emit('retry')">重新加载</el-button>
  </div>
</template>

<style scoped>
.error-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-9) var(--space-6);
  text-align: center;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.error-title {
  margin: 0;
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-danger);
}

.error-desc {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}
</style>
