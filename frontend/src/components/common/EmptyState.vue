<script setup lang="ts">
withDefaults(defineProps<{ title?: string; description?: string }>(), {
  title: '暂无数据',
  description: '当前条件下没有可展示的内容',
})
</script>

<template>
  <div class="empty-state">
    <svg
      class="empty-illustration"
      viewBox="0 0 96 72"
      fill="none"
      aria-hidden="true"
    >
      <rect x="18" y="12" width="46" height="52" rx="6" class="empty-stroke" />
      <path d="M28 26h26M28 35h20M28 44h24" class="empty-stroke empty-stroke--light" />
      <circle cx="70" cy="20" r="8" class="empty-stroke" />
      <circle cx="76" cy="52" r="5" class="empty-stroke empty-stroke--light" />
      <path d="M64 24l6 18" class="empty-stroke empty-stroke--light" />
    </svg>
    <p class="empty-title">{{ title }}</p>
    <p class="empty-desc">{{ description }}</p>
    <slot />
  </div>
</template>

<style scoped>
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-8) var(--space-6);
  text-align: center;
  background-color: var(--color-bg-surface);
  border: 1px dashed var(--color-border-strong);
  border-radius: var(--radius-lg);
}

.empty-illustration {
  width: 88px;
  height: 66px;
  margin-bottom: var(--space-1);
  color: var(--color-primary-light-5);
}

.empty-stroke {
  stroke: currentColor;
  stroke-width: 1.5;
  stroke-linecap: round;
  stroke-linejoin: round;
}

.empty-stroke--light {
  opacity: 0.6;
}

.empty-title {
  margin: 0;
  font-size: var(--font-size-md);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
}

.empty-desc {
  max-width: 420px;
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}
</style>
