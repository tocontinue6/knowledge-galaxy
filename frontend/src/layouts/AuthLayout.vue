<script setup lang="ts">
import { RouterView } from 'vue-router'
</script>

<template>
  <div class="auth-layout">
    <aside class="auth-showcase">
      <div class="showcase-top">
        <span class="brand-mark">KG</span>
        <span class="brand-name">Knowledge Galaxy</span>
      </div>
      <div class="showcase-body">
        <p class="showcase-eyebrow">AI Research OS</p>
        <h1 class="showcase-title">让文献、知识与证据<br />在同一张星图里生长。</h1>
        <p class="showcase-desc">
          从 PDF 解析到结构化知识，从 RAG 问答到知识图谱，
          每一个结论都能回到原文页码。
        </p>
        <ul class="showcase-list">
          <li>项目驱动的文献与知识空间</li>
          <li>可追溯的引用与证据链</li>
          <li>AI 推荐、人工确认的知识关系</li>
          <li>基于已审核知识的前沿空白分析</li>
        </ul>
      </div>
      <p class="showcase-foot">Knowledge Galaxy · Research Workspace</p>
    </aside>

    <main class="auth-main">
      <div class="auth-card">
        <header class="auth-brand">
          <p class="auth-eyebrow">Welcome</p>
          <h2 class="auth-title">进入科研工作台</h2>
        </header>
        <RouterView />
      </div>
      <p class="auth-footer">AI Research OS · 证据驱动的科研知识管理</p>
    </main>
  </div>
</template>

<style scoped>
.auth-layout {
  display: grid;
  grid-template-columns: minmax(0, 1.1fr) minmax(0, 1fr);
  min-height: 100%;
  background-color: var(--color-bg-page);
}

.auth-showcase {
  position: relative;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: var(--space-9) var(--space-8);
  color: var(--color-text-primary);
  background-color: var(--color-primary-soft);
  background-image:
    radial-gradient(640px 420px at 12% 8%, rgba(113, 142, 175, 0.26), transparent 68%),
    radial-gradient(560px 420px at 92% 88%, rgba(148, 134, 182, 0.22), transparent 70%);
  border-right: 1px solid var(--color-border);
}

.showcase-top {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  font-family: var(--font-family-display);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  letter-spacing: 0.04em;
  color: #ffffff;
  background-image: linear-gradient(135deg, var(--color-primary), var(--color-ai));
  border-radius: var(--radius-md);
  box-shadow: 0 4px 12px rgba(113, 142, 175, 0.28);
}

.brand-name {
  font-family: var(--font-family-display);
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
}

.showcase-body {
  max-width: 460px;
  margin: var(--space-8) 0;
}

.showcase-eyebrow {
  margin: 0 0 var(--space-4);
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.18em;
  text-transform: uppercase;
  color: var(--color-primary);
}

.showcase-title {
  margin: 0 0 var(--space-4);
  font-family: var(--font-family-display);
  font-size: var(--font-size-display);
  font-weight: var(--font-weight-bold);
  line-height: 1.2;
  letter-spacing: -0.01em;
}

.showcase-desc {
  margin: 0 0 var(--space-6);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.showcase-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.showcase-list li {
  position: relative;
  padding-left: var(--space-5);
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.showcase-list li::before {
  content: '';
  position: absolute;
  left: 0;
  top: 50%;
  width: 14px;
  height: 1px;
  background-color: var(--color-primary-light-3);
}

.showcase-foot {
  margin: 0;
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.12em;
  color: var(--color-text-tertiary);
}

.auth-main {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--space-4);
  padding: var(--space-7);
}

.auth-card {
  width: 100%;
  max-width: 380px;
  padding: var(--space-7) var(--space-6);
  background-color: var(--color-bg-card);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-modal);
  box-shadow: var(--shadow-sm);
}

.auth-brand {
  margin-bottom: var(--space-6);
}

.auth-eyebrow {
  margin: 0 0 var(--space-2);
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.auth-title {
  margin: 0;
  font-family: var(--font-family-display);
  font-size: var(--font-size-2xl);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.auth-footer {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

@media (max-width: 900px) {
  .auth-layout {
    grid-template-columns: 1fr;
  }

  .auth-showcase {
    display: none;
  }
}
</style>
