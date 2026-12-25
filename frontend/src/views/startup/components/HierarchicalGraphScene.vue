<script setup lang="ts">
withDefaults(defineProps<{ mode?: 'structure' | 'gap' }>(), { mode: 'structure' })
</script>

<template>
  <div class="scene graph-scene" :class="{ 'is-gap': mode === 'gap' }">
    <div class="graph-stage">
      <svg class="graph-lines" viewBox="0 0 840 460" preserveAspectRatio="none" aria-hidden="true">
        <path class="edge" d="M420 230 L420 108" />
        <path class="edge edge-2" d="M420 230 L246 230" />
        <path class="edge edge-3" d="M420 230 L594 230" />
        <path class="edge edge-4" :class="{ 'is-gap-edge': mode === 'gap' }" d="M420 230 L420 352" />
        <path class="edge edge-sub" d="M246 230 L160 160" />
        <path class="edge edge-sub edge-sub-2" d="M594 230 L680 160" />
        <path class="edge edge-sub edge-sub-3" d="M594 230 L680 300" />
        <path
          v-if="mode === 'gap'"
          class="edge edge-candidate"
          d="M420 352 L640 352"
        />
      </svg>

      <div class="node node-center">
        <p class="node-kicker">当前论文</p>
        <p class="node-title">论文核心主题</p>
        <p class="node-sub">Research Article</p>
      </div>

      <div class="node node-bg">
        <p class="node-title">研究背景</p>
        <p class="node-sub">概念 · 问题定义</p>
        <span class="evidence-tag">第 1 页</span>
      </div>

      <div class="node node-method">
        <p class="node-title">研究方法</p>
        <p class="node-sub">模型 · 策略 · 流程</p>
        <span class="evidence-tag">第 3 页</span>
      </div>

      <div class="node node-result">
        <p class="node-title">实验结果</p>
        <p class="node-sub">数据集 · 指标 · 结论</p>
        <span class="evidence-tag">第 5 页</span>
      </div>

      <div class="node node-gap" :class="{ 'is-emphasized': mode === 'gap' }">
        <p class="node-title">不足与局限</p>
        <p class="node-sub">边界条件 · 待验证问题</p>
        <span class="evidence-tag">第 7 页</span>
      </div>

      <div v-if="mode === 'structure'" class="sub-node sub-a">问题定义</div>
      <div v-if="mode === 'structure'" class="sub-node sub-b">评价指标</div>
      <div v-if="mode === 'structure'" class="sub-node sub-c">数据集</div>

      <div v-if="mode === 'gap'" class="candidate-card">
        <p class="candidate-tag">AI 分析 · 待验证</p>
        <p class="candidate-title">候选研究问题</p>
        <p class="candidate-desc">现有结果与局限之间存在待补充的验证方向</p>
      </div>
    </div>
  </div>
</template>

<style scoped>
.graph-scene {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
}

.graph-stage {
  position: relative;
  width: min(840px, 92%);
  aspect-ratio: 840 / 460;
  max-height: 100%;
}

.graph-lines {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  overflow: visible;
}

.edge {
  fill: none;
  stroke: var(--ros-node-evidence);
  stroke-width: 1.6;
  stroke-dasharray: 520;
  stroke-dashoffset: 520;
  animation: edge-draw 520ms cubic-bezier(0.22, 1, 0.36, 1) forwards;
}

.edge-2 { animation-delay: 120ms; }
.edge-3 { animation-delay: 200ms; }
.edge-4 { animation-delay: 280ms; }
.edge-sub { stroke-dasharray: 140; stroke-dashoffset: 140; animation-delay: 380ms; }
.edge-sub-2 { animation-delay: 440ms; }
.edge-sub-3 { animation-delay: 500ms; }
.edge-candidate {
  stroke-dasharray: 6 6;
  stroke-dashoffset: 0;
  animation: fade-only 420ms 420ms ease both;
}

.edge.is-gap-edge {
  stroke: var(--ros-node-gap);
  stroke-width: 2;
}

.node {
  position: absolute;
  width: 178px;
  padding: 12px 14px;
  background-color: var(--ros-surface);
  border: 1px solid var(--ros-border);
  border-radius: 12px;
  box-shadow: var(--ros-card-shadow);
  opacity: 0;
  animation: node-in 380ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.node-center {
  top: 50%;
  left: 50%;
  width: 188px;
  padding: 14px 16px;
  text-align: center;
  border-color: var(--ros-border-strong);
  box-shadow:
    0 0 0 3px rgba(113, 142, 175, 0.1),
    var(--ros-card-shadow);
  transform: translate(-50%, -50%);
  animation-delay: 60ms;
}

.node-bg {
  top: 4%;
  left: 50%;
  border-color: var(--ros-node-background);
  box-shadow:
    0 0 0 3px rgba(102, 133, 165, 0.13),
    var(--ros-card-shadow);
  transform: translateX(-50%);
  animation-delay: 180ms;
}

.node-method {
  top: 50%;
  left: 8%;
  border-color: var(--ros-node-method);
  box-shadow:
    0 0 0 3px rgba(91, 140, 120, 0.13),
    var(--ros-card-shadow);
  transform: translateY(-50%);
  animation-delay: 280ms;
}

.node-result {
  top: 50%;
  right: 8%;
  border-color: var(--ros-node-result);
  box-shadow:
    0 0 0 3px rgba(177, 138, 91, 0.14),
    var(--ros-card-shadow);
  transform: translateY(-50%);
  animation-delay: 360ms;
}

.node-gap {
  bottom: 3%;
  left: 50%;
  border-color: var(--ros-node-gap);
  box-shadow:
    0 0 0 3px rgba(130, 118, 166, 0.13),
    var(--ros-card-shadow);
  transform: translateX(-50%);
  animation-delay: 440ms;
}

.node-gap.is-emphasized {
  border-color: var(--ros-node-gap);
  box-shadow:
    0 0 0 3px rgba(130, 118, 166, 0.2),
    var(--ros-card-shadow);
}

.node-kicker {
  margin: 0 0 2px;
  font-family: var(--font-family-mono);
  font-size: 9px;
  letter-spacing: 0.1em;
  color: var(--ros-text-muted);
}

.node-title {
  margin: 0;
  font-size: 13px;
  font-weight: var(--font-weight-medium);
  color: var(--ros-text-primary);
}

.node-sub {
  margin: 3px 0 0;
  font-size: 10px;
  color: var(--ros-text-secondary);
}

.evidence-tag {
  display: inline-block;
  padding: 2px 6px;
  margin-top: 8px;
  font-size: 9px;
  color: var(--ros-text-muted);
  background-color: var(--ros-surface-muted);
  border-radius: 999px;
  opacity: 0;
  animation: fade-only 320ms 520ms ease both;
}

.node-bg .evidence-tag {
  color: #5b7997;
  background-color: rgba(102, 133, 165, 0.12);
}

.node-method .evidence-tag {
  color: #4f7d6b;
  background-color: rgba(91, 140, 120, 0.12);
}

.node-result .evidence-tag {
  color: #96744b;
  background-color: rgba(177, 138, 91, 0.14);
}

.node-gap .evidence-tag {
  color: #75689b;
  background-color: rgba(130, 118, 166, 0.14);
}

.sub-node {
  position: absolute;
  padding: 5px 10px;
  font-size: 10px;
  color: var(--ros-text-secondary);
  background-color: var(--ros-surface);
  border: 1px solid var(--ros-border);
  border-radius: 999px;
  opacity: 0;
  animation: fade-only 300ms 560ms ease both;
}

.sub-a {
  top: 18%;
  left: 8%;
  color: #55728f;
  background-color: rgba(102, 133, 165, 0.08);
  border-color: rgba(102, 133, 165, 0.45);
}

.sub-b {
  top: 18%;
  right: 8%;
  color: #8a6a42;
  background-color: rgba(177, 138, 91, 0.09);
  border-color: rgba(177, 138, 91, 0.45);
}

.sub-c {
  right: 8%;
  bottom: 18%;
  color: #4f7a68;
  background-color: rgba(91, 140, 120, 0.08);
  border-color: rgba(91, 140, 120, 0.45);
}

.candidate-card {
  position: absolute;
  right: 2%;
  bottom: 1%;
  width: 220px;
  padding: 12px 14px;
  background-color: rgba(130, 118, 166, 0.05);
  border: 1px dashed var(--ros-node-gap);
  border-radius: 12px;
  box-shadow: 0 0 0 3px rgba(130, 118, 166, 0.1);
  opacity: 0;
  animation: node-in 420ms 420ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.candidate-tag {
  display: inline-block;
  padding: 2px 7px;
  margin: 0 0 6px;
  font-size: 9px;
  color: var(--ros-ai-text);
  background-color: var(--ros-ai-bg);
  border-radius: 999px;
}

.candidate-title {
  margin: 0;
  font-size: 12px;
  font-weight: var(--font-weight-medium);
  color: var(--ros-text-primary);
}

.candidate-desc {
  margin: 4px 0 0;
  font-size: 10px;
  line-height: 1.5;
  color: var(--ros-text-secondary);
}

@keyframes edge-draw {
  to { stroke-dashoffset: 0; }
}

@keyframes node-in {
  from {
    opacity: 0;
    translate: 0 8px;
  }
  to {
    opacity: 1;
    translate: 0 0;
  }
}

@keyframes fade-only {
  from { opacity: 0; }
  to { opacity: 1; }
}

@media (max-width: 760px) {
  .graph-stage {
    width: 100%;
    aspect-ratio: auto;
    display: flex;
    flex-direction: column;
    align-items: stretch;
    gap: 8px;
    padding: 8px;
  }

  .graph-lines,
  .sub-node {
    display: none;
  }

  .node,
  .node-center,
  .node-bg,
  .node-method,
  .node-result,
  .node-gap {
    position: static;
    width: 100%;
    transform: none;
  }

  .node-center {
    order: -1;
    text-align: left;
  }

  .candidate-card {
    position: static;
    width: 100%;
  }
}
</style>
