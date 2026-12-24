<template>
  <div class="scene paper-scene">
    <article class="paper-card">
      <p class="paper-tag">PAPER · 论文页面</p>
      <h3 class="paper-title">Hierarchical Knowledge Extraction from Research Articles</h3>
      <p class="paper-authors">Authors · Journal · 2026</p>
      <div class="paper-lines">
        <span class="line w-96"></span>
        <span class="line w-88"></span>
        <span class="line w-92"></span>
        <span class="line w-70"></span>
      </div>
      <div class="paper-highlight">
        <span class="line w-92"></span>
        <span class="line w-78"></span>
      </div>
      <div class="paper-sections">
        <span class="section-chip">研究背景</span>
        <span class="section-chip">研究方法</span>
        <span class="section-chip">实验结果</span>
        <span class="section-chip">不足与局限</span>
      </div>
    </article>

    <svg class="paper-link" viewBox="0 0 120 60" aria-hidden="true">
      <path class="link-path" d="M4 30 H60 L92 18" />
      <path class="link-path link-delay" d="M60 30 L92 42" />
    </svg>

    <div class="knowledge-card">
      <p class="knowledge-tag">结构化知识</p>
      <div class="knowledge-row">
        <span class="dot is-bg"></span>
        <span>研究问题与概念定义</span>
      </div>
      <div class="knowledge-row">
        <span class="dot is-method"></span>
        <span>模型、策略与工作流程</span>
      </div>
      <div class="knowledge-row">
        <span class="dot is-result"></span>
        <span>数据集、指标与实验结论</span>
      </div>
      <div class="knowledge-row">
        <span class="dot is-gap"></span>
        <span>局限与待验证问题</span>
      </div>
      <p class="knowledge-evidence">来源：论文第 3 页 · 第 2 节</p>
    </div>
  </div>
</template>

<style scoped>
.paper-scene {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 28px;
}

.paper-card {
  width: min(380px, 46%);
  padding: 26px 26px 22px;
  background-color: var(--ros-surface);
  border: 1px solid var(--ros-border);
  border-radius: 14px;
  box-shadow: var(--ros-card-shadow);
  opacity: 0;
  animation: paper-in 520ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.paper-tag,
.knowledge-tag {
  margin: 0 0 10px;
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.12em;
  color: var(--ros-text-muted);
}

.paper-title {
  margin: 0 0 6px;
  font-family: var(--font-family-display);
  font-size: 17px;
  font-weight: var(--font-weight-bold);
  line-height: 1.4;
  color: var(--ros-text-primary);
}

.paper-authors {
  margin: 0 0 16px;
  font-size: 11px;
  color: var(--ros-text-muted);
}

.paper-lines,
.paper-highlight {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.paper-highlight {
  padding: 12px;
  margin: 14px 0;
  background-color: var(--ros-primary-soft);
  border-radius: 8px;
  animation: highlight-in 420ms 380ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.line {
  display: block;
  height: 6px;
  background-color: var(--ros-border);
  border-radius: 3px;
  opacity: 0;
  animation: line-in 260ms ease both;
}

.paper-lines .line:nth-child(1) { animation-delay: 140ms; }
.paper-lines .line:nth-child(2) { animation-delay: 220ms; }
.paper-lines .line:nth-child(3) { animation-delay: 300ms; }
.paper-lines .line:nth-child(4) { animation-delay: 380ms; }

.w-70 { width: 70%; }
.w-78 { width: 78%; }
.w-88 { width: 88%; }
.w-92 { width: 92%; }
.w-96 { width: 96%; }

.paper-sections {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 4px;
}

.section-chip {
  padding: 3px 8px;
  font-size: 10px;
  color: var(--ros-text-secondary);
  background-color: var(--ros-surface-muted);
  border: 1px solid var(--ros-border);
  border-radius: 999px;
  opacity: 0;
  animation: line-in 260ms 520ms ease both;
}

.paper-link {
  flex: none;
  width: 110px;
  height: 60px;
  overflow: visible;
}

.link-path {
  fill: none;
  stroke: var(--ros-node-evidence);
  stroke-width: 1.4;
  stroke-dasharray: 140;
  stroke-dashoffset: 140;
  animation: draw-link 520ms 420ms cubic-bezier(0.22, 1, 0.36, 1) forwards;
}

.link-delay {
  animation-delay: 560ms;
}

.knowledge-card {
  width: min(290px, 38%);
  padding: 20px;
  background-color: var(--ros-surface);
  border: 1px solid var(--ros-border);
  border-radius: 14px;
  box-shadow: var(--ros-card-shadow);
  opacity: 0;
  animation: paper-in 520ms 360ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.knowledge-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 0;
  font-size: 12px;
  color: var(--ros-text-primary);
  border-bottom: 1px solid var(--ros-border);
}

.knowledge-row:last-of-type {
  border-bottom: none;
}

.dot {
  flex: none;
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.dot.is-bg { background-color: var(--ros-node-background); }
.dot.is-method { background-color: var(--ros-node-method); }
.dot.is-result { background-color: var(--ros-node-result); }
.dot.is-gap { background-color: var(--ros-node-gap); }

.knowledge-evidence {
  margin: 12px 0 0;
  padding: 6px 8px;
  font-size: 10px;
  color: var(--ros-text-muted);
  background-color: var(--ros-surface-muted);
  border-radius: 6px;
}

@keyframes paper-in {
  from {
    opacity: 0;
    transform: translateY(12px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@keyframes line-in {
  from { opacity: 0; }
  to { opacity: 0.85; }
}

@keyframes highlight-in {
  from {
    opacity: 0;
    transform: scaleX(0.96);
    transform-origin: left center;
  }
  to {
    opacity: 1;
    transform: scaleX(1);
  }
}

@keyframes draw-link {
  to { stroke-dashoffset: 0; }
}

@media (max-width: 760px) {
  .paper-scene {
    flex-direction: column;
    gap: 14px;
  }

  .paper-card,
  .knowledge-card {
    width: 100%;
    max-width: 360px;
  }

  .paper-link {
    display: none;
  }
}
</style>
