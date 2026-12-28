<script setup lang="ts">
import type { DemoPaper } from './demoPapers'

defineProps<{
  paper: DemoPaper
}>()
</script>

<template>
  <article class="paper-card" :style="{ '--paper-accent': paper.accent }">
    <header class="paper-head">
      <span class="paper-venue">{{ paper.venue }} · {{ paper.year }}</span>
      <span class="paper-demo">DEMO</span>
    </header>
    <h3 class="paper-title">{{ paper.title }}</h3>
    <p class="paper-authors">{{ paper.authors }}</p>
    <div class="paper-rule"></div>
    <p class="paper-abstract">
      <span class="paper-abstract-label">Abstract.</span>
      {{ paper.abstract }}
    </p>
    <div class="paper-lines" aria-hidden="true">
      <span></span>
      <span></span>
      <span></span>
    </div>
    <footer class="paper-foot">
      <span>{{ paper.identifier }}</span>
      <span class="paper-page">p. 1</span>
    </footer>
  </article>
</template>

<style scoped>
.paper-card {
  display: flex;
  flex-direction: column;
  width: 100%;
  height: 100%;
  padding: 9px 10px 8px;
  overflow: hidden;
  font-family: Georgia, 'Times New Roman', serif;
  color: #2f3a4c;
  background-color: rgba(255, 255, 255, 0.96);
  border: 1px solid var(--paper-accent, #718eaf);
  border-radius: 12px;
  box-shadow:
    0 0 0 3px color-mix(in srgb, var(--paper-accent, #718eaf) 13%, transparent),
    var(--ros-card-shadow, 0 2px 12px rgba(39, 55, 75, 0.04));
}

.paper-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  margin-bottom: 5px;
  font-family: var(--font-family-mono);
  font-size: 6.5px;
  letter-spacing: 0.04em;
  color: #7b8ba1;
}

.paper-venue {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.paper-demo {
  flex: none;
  padding: 1px 4px;
  font-size: 5.5px;
  letter-spacing: 0.08em;
  color: var(--paper-accent, #718eaf);
  border: 1px solid currentColor;
  border-radius: 999px;
  opacity: 0.75;
}

.paper-title {
  margin: 0 0 4px;
  font-size: 9.5px;
  font-weight: 700;
  line-height: 1.25;
  color: #243044;
}

.paper-authors {
  margin: 0;
  font-size: 6.5px;
  line-height: 1.4;
  color: #65758c;
}

.paper-rule {
  height: 1px;
  margin: 6px 0 5px;
  background-color: #dfe6ef;
}

.paper-abstract {
  display: -webkit-box;
  flex: 1;
  margin: 0;
  overflow: hidden;
  font-size: 6.5px;
  line-height: 1.5;
  color: #536277;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 5;
}

.paper-abstract-label {
  font-weight: 700;
  color: #2f3a4c;
}

.paper-lines {
  display: flex;
  flex-direction: column;
  gap: 3px;
  margin-top: 5px;
}

.paper-lines span {
  display: block;
  height: 2px;
  background-color: #e3e9f1;
  border-radius: 2px;
}

.paper-lines span:nth-child(2) {
  width: 86%;
}

.paper-lines span:nth-child(3) {
  width: 68%;
}

.paper-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 4px;
  margin-top: 6px;
  font-family: var(--font-family-mono);
  font-size: 5.5px;
  color: #8a99ad;
}

.paper-foot span:first-child {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.paper-page {
  flex: none;
}
</style>
