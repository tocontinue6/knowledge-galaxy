<script setup lang="ts">
import { RouterView } from 'vue-router'
</script>

<template>
  <div class="auth-layout">
    <!-- 登录页背景只提供安静、低对比度的静态科研氛围，不播放产品宣传动画 -->
    <div class="auth-backdrop" aria-hidden="true">
      <div class="orbit orbit-outer"></div>
      <div class="orbit orbit-inner"></div>
      <div class="orbit-dot orbit-dot-a"></div>
      <div class="orbit-dot orbit-dot-b"></div>
      <div class="orbit-dot orbit-dot-c"></div>
      <div class="paper-outline paper-a">
        <span></span><span></span><span></span><span></span>
      </div>
      <div class="paper-outline paper-b">
        <span></span><span></span><span></span>
      </div>
      <div class="paper-outline paper-c">
        <span></span><span></span><span></span><span></span><span></span>
      </div>
    </div>

    <header class="auth-brand">
      <div class="brand-row">
        <span class="brand-mark">KG</span>
        <div class="brand-text">
          <span class="brand-name">Knowledge Galaxy</span>
          <span class="brand-eyebrow">RESEARCH OS</span>
        </div>
      </div>
    </header>

    <main class="auth-main">
      <div class="auth-card">
        <RouterView />
      </div>
      <p class="auth-tagline">文献 · 知识 · 证据，让科研脉络清晰可见</p>
    </main>

    <footer class="auth-foot">ResearchOS · AI Research Workspace</footer>
  </div>
</template>

<style scoped>
.auth-layout {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  padding: 40px 16px 28px;
  overflow: hidden;
  background-color: var(--ros-bg, var(--color-bg-page));
}

/* 静态低对比度背景：圆形轨道 + 论文页面轮廓 */
.auth-backdrop {
  position: absolute;
  inset: 0;
  pointer-events: none;
  user-select: none;
}

.orbit {
  position: absolute;
  top: 50%;
  left: 50%;
  border: 1px solid var(--ros-border, var(--color-border));
  border-radius: 50%;
  opacity: 0.55;
  transform: translate(-50%, -50%);
}

.orbit-outer {
  width: 660px;
  height: 660px;
}

.orbit-inner {
  width: 460px;
  height: 460px;
  opacity: 0.4;
}

.orbit-dot {
  position: absolute;
  width: 7px;
  height: 7px;
  background-color: var(--ros-primary-soft, var(--color-primary-soft));
  border: 1px solid var(--ros-border-strong, var(--color-border-strong));
  border-radius: 50%;
}

.orbit-dot-a {
  top: 50%;
  left: 50%;
  transform: translate(-50%, -336px);
}

.orbit-dot-b {
  top: 50%;
  left: 50%;
  transform: translate(236px, 126px);
  opacity: 0.75;
}

.orbit-dot-c {
  top: 50%;
  left: 50%;
  transform: translate(-232px, -74px);
  opacity: 0.65;
}

.paper-outline {
  position: absolute;
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 128px;
  height: 164px;
  padding: 20px 16px;
  background-color: rgba(255, 255, 255, 0.42);
  border: 1px solid var(--ros-border, var(--color-border));
  border-radius: 10px;
  opacity: 0.6;
}

.paper-outline span {
  display: block;
  height: 4px;
  background-color: var(--ros-border, var(--color-border));
  border-radius: 2px;
  opacity: 0.55;
}

.paper-outline span:first-child {
  width: 62%;
  height: 6px;
  opacity: 0.8;
}

.paper-outline span:last-child {
  width: 48%;
}

.paper-a {
  top: 12%;
  left: 9%;
  transform: rotate(-7deg);
}

.paper-b {
  right: 10%;
  bottom: 14%;
  transform: rotate(6deg);
}

.paper-c {
  left: 15%;
  bottom: 10%;
  width: 112px;
  height: 142px;
  opacity: 0.38;
  transform: rotate(4deg);
}

.auth-brand {
  position: relative;
  z-index: 1;
  margin-bottom: 26px;
  text-align: center;
}

.brand-row {
  display: inline-flex;
  align-items: center;
  gap: 12px;
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  font-family: var(--font-family-display);
  font-size: 13px;
  font-weight: var(--font-weight-bold);
  letter-spacing: 0.04em;
  color: #ffffff;
  background-color: var(--ros-primary, var(--color-primary));
  border-radius: 10px;
}

.brand-text {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 1px;
}

.brand-name {
  font-family: var(--font-family-display);
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  line-height: 1.2;
  color: var(--ros-text-primary, var(--color-text-primary));
}

.brand-eyebrow {
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.18em;
  color: var(--ros-text-muted, var(--color-text-tertiary));
}

.auth-main {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 18px;
  width: 100%;
}

.auth-card {
  width: 100%;
  max-width: 420px;
  padding: 34px 36px 32px;
  background-color: var(--ros-surface, var(--color-bg-surface));
  border: 1px solid var(--ros-border, var(--color-border));
  border-radius: var(--radius-xl, 16px);
  box-shadow: var(--ros-panel-shadow, var(--shadow-lg));
}

.auth-tagline {
  margin: 0;
  font-size: var(--font-size-xs);
  letter-spacing: 0.04em;
  color: var(--ros-text-secondary, var(--color-text-secondary));
  text-align: center;
}

.auth-foot {
  position: relative;
  z-index: 1;
  margin-top: 26px;
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.12em;
  color: var(--ros-text-muted, var(--color-text-tertiary));
}

@media (max-width: 760px) {
  .orbit-outer {
    width: 520px;
    height: 520px;
  }

  .orbit-inner {
    width: 360px;
    height: 360px;
  }

  .paper-outline {
    display: none;
  }

  .orbit-dot {
    display: none;
  }

  .auth-card {
    max-width: calc(100vw - 32px);
    padding: 26px 20px 24px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .auth-layout * {
    animation: none !important;
    transition: none !important;
  }
}
</style>
