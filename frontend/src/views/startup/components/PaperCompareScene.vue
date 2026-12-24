<template>
  <div class="scene compare-scene">
    <div class="compare-grid">
      <article class="compare-paper compare-left">
        <p class="paper-tag">论文 A</p>
        <h3>基于图结构的文献知识抽取</h3>
        <div class="compare-row">
          <span class="row-label">研究方法</span>
          <span class="row-value">层级图建模</span>
        </div>
        <div class="compare-row">
          <span class="row-label">数据集</span>
          <span class="row-value">学术文献语料</span>
        </div>
        <div class="compare-row">
          <span class="row-label">评价指标</span>
          <span class="row-value">F1 / 可追溯率</span>
        </div>
      </article>

      <svg class="compare-lines" viewBox="0 0 120 220" aria-hidden="true">
        <path class="compare-line" d="M4 48 H116" />
        <path class="compare-line line-delay" d="M4 112 H116" />
        <path class="compare-line line-delay-2" d="M4 176 H116" />
      </svg>

      <article class="compare-paper compare-right">
        <p class="paper-tag">论文 B</p>
        <h3>跨论文证据对齐与比较阅读</h3>
        <div class="compare-row">
          <span class="row-label">研究方法</span>
          <span class="row-value">证据链对齐</span>
        </div>
        <div class="compare-row">
          <span class="row-label">数据集</span>
          <span class="row-value">多论文样本集</span>
        </div>
        <div class="compare-row">
          <span class="row-label">评价指标</span>
          <span class="row-value">一致性 / 召回率</span>
        </div>
      </article>

      <div class="compare-result">
        <p class="result-tag">比较结论</p>
        <p class="result-text">方法路径不同，但都强调结论需要回到原文证据。</p>
      </div>
    </div>
  </div>
</template>

<style scoped>
.compare-scene {
  display: flex;
  align-items: center;
  justify-content: center;
}

.compare-grid {
  position: relative;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 120px minmax(0, 1fr);
  align-items: center;
  gap: 10px;
  width: min(860px, 94%);
}

.compare-paper {
  padding: 20px 22px;
  background-color: var(--ros-surface);
  border: 1px solid var(--ros-border);
  border-radius: 14px;
  box-shadow: var(--ros-card-shadow);
  opacity: 0;
}

.compare-left {
  animation: compare-left-in 480ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.compare-right {
  animation: compare-right-in 480ms 120ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.paper-tag {
  margin: 0 0 8px;
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.12em;
  color: var(--ros-text-muted);
}

.compare-paper h3 {
  margin: 0 0 14px;
  font-family: var(--font-family-display);
  font-size: 15px;
  font-weight: var(--font-weight-bold);
  line-height: 1.4;
  color: var(--ros-text-primary);
}

.compare-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 8px 0;
  border-top: 1px solid var(--ros-border);
  opacity: 0;
  animation: fade-row 320ms ease both;
}

.compare-left .compare-row:nth-of-type(1) { animation-delay: 280ms; }
.compare-left .compare-row:nth-of-type(2) { animation-delay: 360ms; }
.compare-left .compare-row:nth-of-type(3) { animation-delay: 440ms; }
.compare-right .compare-row:nth-of-type(1) { animation-delay: 360ms; }
.compare-right .compare-row:nth-of-type(2) { animation-delay: 440ms; }
.compare-right .compare-row:nth-of-type(3) { animation-delay: 520ms; }

.row-label {
  font-size: 11px;
  color: var(--ros-text-muted);
}

.row-value {
  font-size: 12px;
  font-weight: var(--font-weight-medium);
  color: var(--ros-text-primary);
}

.compare-lines {
  width: 100%;
  height: 220px;
  overflow: visible;
}

.compare-line {
  fill: none;
  stroke: var(--ros-info);
  stroke-width: 1.4;
  stroke-dasharray: 140;
  stroke-dashoffset: 140;
  animation: compare-draw 520ms 320ms cubic-bezier(0.22, 1, 0.36, 1) forwards;
}

.line-delay { animation-delay: 400ms; }
.line-delay-2 { animation-delay: 480ms; }

.compare-result {
  grid-column: 1 / -1;
  justify-self: center;
  max-width: 460px;
  padding: 12px 18px;
  margin-top: 14px;
  text-align: center;
  background-color: var(--ros-surface);
  border: 1px solid var(--ros-border);
  border-radius: 12px;
  box-shadow: var(--ros-card-shadow);
  opacity: 0;
  animation: fade-row 420ms 620ms ease both;
}

.result-tag {
  margin: 0 0 4px;
  font-size: 10px;
  color: var(--ros-node-result);
}

.result-text {
  margin: 0;
  font-size: 12px;
  color: var(--ros-text-primary);
}

@keyframes compare-left-in {
  from {
    opacity: 0;
    transform: translateX(-18px);
  }
  to {
    opacity: 1;
    transform: translateX(0);
  }
}

@keyframes compare-right-in {
  from {
    opacity: 0;
    transform: translateX(18px);
  }
  to {
    opacity: 1;
    transform: translateX(0);
  }
}

@keyframes fade-row {
  from { opacity: 0; }
  to { opacity: 1; }
}

@keyframes compare-draw {
  to { stroke-dashoffset: 0; }
}

@media (max-width: 760px) {
  .compare-grid {
    grid-template-columns: 1fr;
  }

  .compare-lines {
    display: none;
  }

  .compare-result {
    grid-column: auto;
  }
}
</style>
