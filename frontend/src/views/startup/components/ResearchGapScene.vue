<script setup lang="ts">
import HierarchicalGraphScene from './HierarchicalGraphScene.vue'
</script>

<template>
  <div class="gap-scene">
    <HierarchicalGraphScene mode="gap" />
  </div>
</template>

<style scoped>
.gap-scene {
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  min-height: 0;
}
</style>
