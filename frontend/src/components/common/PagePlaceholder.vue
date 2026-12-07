<script setup lang="ts">
withDefaults(defineProps<{ title: string; description?: string }>(), {
  description: '页面骨架已就位，业务逻辑待实现',
})
</script>

<template>
  <el-card class="page-placeholder" shadow="never">
    <h2 class="placeholder-title">{{ title }}</h2>
    <p class="placeholder-desc">{{ description }}</p>
    <el-tag type="info" effect="plain">待实现</el-tag>
  </el-card>
</template>

<style scoped>
.page-placeholder {
  border-radius: var(--radius-lg);
}

.placeholder-title {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.placeholder-desc {
  margin: 0 0 var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}
</style>
