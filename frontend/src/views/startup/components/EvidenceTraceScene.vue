<template>
  <div class="scene evidence-scene">
    <div class="trace-wrap">
      <div class="conclusion-card">
        <p class="card-tag">知识结论</p>
        <p class="card-title">层级结构能够提升知识抽取的可追溯性</p>
        <p class="card-sub">节点：实验结果 · 评价结论</p>
      </div>

      <svg class="trace-path" viewBox="0 0 360 120" aria-hidden="true">
        <path class="path-main" d="M4 60 H170 Q220 60 260 60 H356" />
        <circle class="path-node" cx="172" cy="60" r="4" />
        <circle class="path-node path-node-2" cx="262" cy="60" r="4" />
      </svg>

      <div class="trace-steps">
        <span class="step-chip">知识结论</span>
        <span class="step-sep">→</span>
        <span class="step-chip">关系证据</span>
        <span class="step-sep">→</span>
        <span class="step-chip is-target">原文证据</span>
      </div>

      <article class="source-card">
        <div class="source-head">
          <span class="paper-tag">论文原文 · 第 5 页 · 第 4.2 节</span>
          <span class="evidence-pill">证据定位</span>
        </div>
        <div class="source-lines">
          <span class="line w-92"></span>
          <span class="line w-80"></span>
          <span class="line w-86"></span>
        </div>
        <div class="source-quote">
          <span class="line w-96"></span>
          <span class="line w-74"></span>
        </div>
        <p class="source-foot">结论与原文段落保持可追溯的引用关系</p>
      </article>
    </div>
  </div>
</template>

<style scoped>
.evidence-scene {
  display: flex;
  align-items: center;
  justify-content: center;
}

.trace-wrap {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 200px minmax(0, 1.2fr);
  grid-template-areas:
    'conclusion path source'
    'steps steps source';
  align-items: center;
  gap: 12px 18px;
  width: min(860px, 94%);
}

.conclusion-card {
  grid-area: conclusion;
  padding: 16px 18px;
  background-color: var(--ros-surface);
  border: 1px solid var(--ros-border);
  border-radius: 12px;
  box-shadow: var(--ros-card-shadow);
  opacity: 0;
  animation: trace-in 420ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.card-tag,
.paper-tag {
  margin: 0 0 6px;
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.1em;
  color: var(--ros-text-muted);
}

.card-title {
  margin: 0 0 6px;
  font-size: 13px;
  font-weight: var(--font-weight-medium);
  line-height: 1.5;
  color: var(--ros-text-primary);
}

.card-sub {
  margin: 0;
  font-size: 10px;
  color: var(--ros-text-secondary);
}

.trace-path {
  grid-area: path;
  width: 100%;
  height: 80px;
  overflow: visible;
}

.path-main {
  fill: none;
  stroke: var(--ros-info);
  stroke-width: 1.6;
  stroke-dasharray: 420;
  stroke-dashoffset: 420;
  animation: trace-draw 560ms 260ms cubic-bezier(0.22, 1, 0.36, 1) forwards;
}

.path-node {
  fill: var(--ros-surface);
  stroke: var(--ros-info);
  stroke-width: 1.6;
  opacity: 0;
  animation: trace-fade 240ms 460ms ease both;
}

.path-node-2 {
  animation-delay: 600ms;
}

.trace-steps {
  grid-area: steps;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  justify-content: center;
  opacity: 0;
  animation: trace-fade 360ms 640ms ease both;
}

.step-chip {
  padding: 4px 10px;
  font-size: 11px;
  color: var(--ros-text-secondary);
  background-color: var(--ros-surface);
  border: 1px solid var(--ros-border);
  border-radius: 999px;
}

.step-chip.is-target {
  color: var(--ros-primary);
  background-color: var(--ros-primary-soft);
  border-color: var(--ros-primary-light-5);
}

.step-sep {
  font-size: 11px;
  color: var(--ros-text-muted);
}

.source-card {
  grid-area: source;
  padding: 18px 20px;
  background-color: var(--ros-surface);
  border: 1px solid var(--ros-border);
  border-radius: 14px;
  box-shadow: var(--ros-card-shadow);
  opacity: 0;
  animation: trace-in 460ms 320ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.source-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 12px;
}

.source-head .paper-tag {
  margin: 0;
}

.evidence-pill {
  padding: 2px 8px;
  font-size: 9px;
  color: var(--ros-ai-text);
  background-color: var(--ros-ai-bg);
  border-radius: 999px;
}

.source-lines {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.source-quote {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px;
  margin-top: 12px;
  background-color: var(--ros-primary-soft);
  border-radius: 8px;
  opacity: 0;
  animation: trace-fade 420ms 720ms ease both;
}

.line {
  display: block;
  height: 6px;
  background-color: var(--ros-border);
  border-radius: 3px;
}

.w-74 { width: 74%; }
.w-80 { width: 80%; }
.w-86 { width: 86%; }
.w-92 { width: 92%; }
.w-96 { width: 96%; }

.source-foot {
  margin: 12px 0 0;
  font-size: 10px;
  color: var(--ros-text-muted);
}

@keyframes trace-in {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@keyframes trace-draw {
  to { stroke-dashoffset: 0; }
}

@keyframes trace-fade {
  from { opacity: 0; }
  to { opacity: 1; }
}

@media (max-width: 760px) {
  .trace-wrap {
    grid-template-columns: 1fr;
    grid-template-areas:
      'conclusion'
      'steps'
      'source';
  }

  .trace-path {
    display: none;
  }
}
</style>
