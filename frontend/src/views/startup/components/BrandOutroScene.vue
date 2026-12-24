<template>
  <div class="scene outro-scene">
    <div class="outro-orbit" aria-hidden="true">
      <span class="outro-ring ring-a"></span>
      <span class="outro-ring ring-b"></span>
      <span class="outro-node node-a"></span>
      <span class="outro-node node-b"></span>
      <span class="outro-node node-c"></span>
      <span class="outro-node node-d"></span>
    </div>
    <div class="outro-mark">KG</div>
    <h1 class="outro-title">ResearchOS</h1>
    <p class="outro-line">让文献、知识与证据，在同一个研究空间中连接。</p>
  </div>
</template>

<style scoped>
.outro-scene {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
}

.outro-orbit {
  position: absolute;
  top: 50%;
  left: 50%;
  width: 320px;
  height: 320px;
  transform: translate(-50%, -50%);
  pointer-events: none;
}

.outro-ring {
  position: absolute;
  inset: 0;
  border: 1px solid var(--ros-border);
  border-radius: 50%;
  opacity: 0;
  animation: outro-fade 520ms ease both;
}

.ring-b {
  inset: 44px;
  opacity: 0;
  animation-delay: 120ms;
}

.outro-node {
  position: absolute;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  opacity: 0;
  animation: outro-fade 420ms 220ms ease both;
}

.node-a {
  top: 4px;
  left: 50%;
  background-color: var(--ros-node-background);
}

.node-b {
  top: 50%;
  right: 6px;
  background-color: var(--ros-node-method);
  animation-delay: 300ms;
}

.node-c {
  bottom: 10px;
  left: 50%;
  background-color: var(--ros-node-result);
  animation-delay: 380ms;
}

.node-d {
  top: 50%;
  left: 6px;
  background-color: var(--ros-node-gap);
  animation-delay: 460ms;
}

.outro-mark {
  position: relative;
  z-index: 1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 60px;
  height: 60px;
  margin-bottom: 16px;
  font-family: var(--font-family-display);
  font-size: 18px;
  font-weight: var(--font-weight-bold);
  color: #ffffff;
  background-color: var(--ros-primary);
  border-radius: 15px;
  opacity: 0;
  animation: outro-mark-in 480ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.outro-title {
  position: relative;
  z-index: 1;
  margin: 0;
  font-family: var(--font-family-display);
  font-size: clamp(26px, 3.6vw, 36px);
  font-weight: var(--font-weight-bold);
  letter-spacing: -0.02em;
  color: var(--ros-text-primary);
  opacity: 0;
  animation: outro-fade 460ms 160ms ease both;
}

.outro-line {
  position: relative;
  z-index: 1;
  margin: 12px 0 0;
  font-size: 13px;
  color: var(--ros-text-secondary);
  opacity: 0;
  animation: outro-fade 460ms 260ms ease both;
}

@keyframes outro-mark-in {
  from {
    opacity: 0;
    transform: scale(0.96);
  }
  to {
    opacity: 1;
    transform: scale(1);
  }
}

@keyframes outro-fade {
  from { opacity: 0; }
  to { opacity: 1; }
}
</style>
