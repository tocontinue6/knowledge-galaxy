<template>
  <div class="scene brand-scene">
    <div class="brand-pages" aria-hidden="true">
      <span class="ghost-page ghost-a"></span>
      <span class="ghost-page ghost-b"></span>
    </div>
    <div class="brand-mark">KG</div>
    <h1 class="brand-title">Knowledge Galaxy</h1>
    <p class="brand-sub">ResearchOS</p>
    <p class="brand-line">让文献、知识与证据，在同一个研究空间中连接。</p>
  </div>
</template>

<style scoped>
.brand-scene {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
}

.brand-pages {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.ghost-page {
  position: absolute;
  width: 150px;
  height: 194px;
  background-color: rgba(255, 255, 255, 0.55);
  border: 1px solid var(--ros-border);
  border-radius: 12px;
  opacity: 0;
  animation: brand-page-in 420ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.ghost-a {
  top: 16%;
  left: 18%;
  transform: rotate(-8deg);
}

.ghost-b {
  right: 16%;
  bottom: 14%;
  transform: rotate(7deg);
  animation-delay: 80ms;
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 64px;
  height: 64px;
  margin-bottom: 18px;
  font-family: var(--font-family-display);
  font-size: 20px;
  font-weight: var(--font-weight-bold);
  letter-spacing: 0.04em;
  color: #ffffff;
  background-color: var(--ros-primary);
  border-radius: 16px;
  opacity: 0;
  animation: brand-mark-in 500ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.brand-title {
  margin: 0;
  font-family: var(--font-family-display);
  font-size: clamp(28px, 4vw, 40px);
  font-weight: var(--font-weight-bold);
  letter-spacing: -0.02em;
  color: var(--ros-text-primary);
  opacity: 0;
  animation: brand-text-in 500ms 120ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.brand-sub {
  margin: 6px 0 0;
  font-family: var(--font-family-mono);
  font-size: 12px;
  letter-spacing: 0.24em;
  text-transform: uppercase;
  color: var(--ros-text-muted);
  opacity: 0;
  animation: brand-text-in 500ms 200ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.brand-line {
  margin: 18px 0 0;
  font-size: 14px;
  color: var(--ros-text-secondary);
  opacity: 0;
  animation: brand-text-in 500ms 300ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

@keyframes brand-page-in {
  from {
    opacity: 0;
    transform: translateY(10px) rotate(-4deg);
  }
  to {
    opacity: 0.75;
  }
}

@keyframes brand-mark-in {
  from {
    opacity: 0;
    transform: scale(0.96);
  }
  to {
    opacity: 1;
    transform: scale(1);
  }
}

@keyframes brand-text-in {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@media (max-width: 760px) {
  .ghost-page {
    display: none;
  }
}
</style>
