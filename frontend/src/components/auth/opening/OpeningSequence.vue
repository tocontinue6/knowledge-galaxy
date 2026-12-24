<script setup lang="ts">
import { computed, onBeforeUnmount, onErrorCaptured, onMounted, ref, type ComponentPublicInstance } from 'vue'
import { DEMO_PAPERS } from './demoPapers'
import PaperPreviewCard from './PaperPreviewCard.vue'

/**
 * 登录页开屏动画（Scientific Orbit）。
 * 首次访问完整播放 7.3 分镜且不可跳过；后续访问播放缩短版并可跳过。
 * 开屏结束后由 AuthLayout 切回现有的登录互动场景。
 */
const props = defineProps<{
  firstTime: boolean
}>()

const emit = defineEmits<{
  (event: 'reveal'): void
  (event: 'finished'): void
}>()

type OpeningPhase = 'logo' | 'orbit' | 'elements' | 'reveal'

const FULL_TIMELINE = { logo: 900, orbit: 1600, elements: 2700, reveal: 3300 }
const REPEAT_TIMELINE = { logo: 350, orbit: 700, elements: 1150, reveal: 1500 }
const STATIC_DURATION = 900

const overlayRef = ref<HTMLElement | null>(null)
const orbitSvgRef = ref<SVGSVGElement | null>(null)
const paperEls = ref<HTMLElement[]>([])
const phase = ref<OpeningPhase>('logo')
const reduced = ref(false)

let raf = 0
let lastTs = 0
let elapsed = 0
let orbitTime = 0
let finished = false
let revealed = false
let pointerTarget = { x: 0, y: 0 }
let pointerCurrent = { x: 0, y: 0 }
let metrics = { centerX: 0, centerY: 0, rx: 0, ry: 0 }
let resizeObserver: ResizeObserver | null = null
let staticTimer: number | undefined

const rootClass = computed(() => ({
  'is-first': props.firstTime,
  'is-repeat': !props.firstTime,
  'is-reduced': reduced.value,
  [`phase-${phase.value}`]: true,
}))

function timeline(): { logo: number; orbit: number; elements: number; reveal: number } {
  return props.firstTime ? FULL_TIMELINE : REPEAT_TIMELINE
}

function phaseAt(ms: number): OpeningPhase {
  const t = timeline()
  if (ms < t.logo) return 'logo'
  if (ms < t.orbit) return 'orbit'
  if (ms < t.elements) return 'elements'
  return 'reveal'
}

function setPhase(next: OpeningPhase): void {
  if (phase.value === next) {
    return
  }
  phase.value = next
  if (next === 'reveal' && !revealed) {
    revealed = true
    emit('reveal')
  }
}

function stopLoop(): void {
  if (raf) {
    cancelAnimationFrame(raf)
    raf = 0
  }
}

function finish(): void {
  if (finished) {
    return
  }
  finished = true
  stopLoop()
  if (staticTimer !== undefined) {
    window.clearTimeout(staticTimer)
    staticTimer = undefined
  }
  if (!revealed) {
    revealed = true
    emit('reveal')
  }
  emit('finished')
}

function skip(): void {
  // 首次访问不可跳过，后续访问允许跳过
  if (props.firstTime) {
    return
  }
  finish()
}

function handleKeydown(event: KeyboardEvent): void {
  if (props.firstTime) {
    return
  }
  if (event.key === 'Escape' || event.key === 'Enter' || event.key === ' ') {
    event.preventDefault()
    skip()
  }
}

function handlePointerMove(event: PointerEvent): void {
  if (reduced.value) {
    return
  }
  const overlay = overlayRef.value
  if (!overlay) {
    return
  }
  const rect = overlay.getBoundingClientRect()
  if (rect.width <= 0 || rect.height <= 0) {
    return
  }
  pointerTarget.x = Math.max(-1, Math.min(1, ((event.clientX - rect.left) / rect.width - 0.5) * 2))
  pointerTarget.y = Math.max(-1, Math.min(1, ((event.clientY - rect.top) / rect.height - 0.5) * 2))
}

function handlePointerLeave(): void {
  pointerTarget.x = 0
  pointerTarget.y = 0
}

function setPaperRef(el: Element | ComponentPublicInstance | null, index: number): void {
  if (el instanceof HTMLElement) {
    paperEls.value[index] = el
  }
}

function measure(): void {
  const overlay = overlayRef.value
  const svg = orbitSvgRef.value
  if (!overlay || !svg) {
    return
  }
  const overlayRect = overlay.getBoundingClientRect()
  const svgRect = svg.getBoundingClientRect()
  if (overlayRect.width <= 0 || svgRect.width <= 0) {
    return
  }
  metrics = {
    centerX: svgRect.left - overlayRect.left + svgRect.width / 2,
    centerY: svgRect.top - overlayRect.top + svgRect.height / 2,
    rx: (svgRect.width * 640) / 1400,
    ry: (svgRect.height * 290) / 800,
  }
}

function easeOutCubic(value: number): number {
  const clamped = Math.max(0, Math.min(1, value))
  return 1 - Math.pow(1 - clamped, 3)
}

function renderPapers(): void {
  const overlay = overlayRef.value
  if (!overlay) {
    return
  }
  const t = timeline()
  const tilt = (18 * Math.PI) / 180
  const cosTilt = Math.cos(tilt)
  const sinTilt = Math.sin(tilt)
  const overlayRect = overlay.getBoundingClientRect()
  const centerX = metrics.centerX || overlayRect.width / 2
  const centerY = metrics.centerY || overlayRect.height / 2

  DEMO_PAPERS.forEach((paper, index) => {
    const el = paperEls.value[index]
    if (!el) {
      return
    }
    const angle = paper.phase + (orbitTime / paper.period) * Math.PI * 2
    const lx = Math.cos(angle) * metrics.rx
    const ly = Math.sin(angle) * metrics.ry
    const x = centerX + lx * cosTilt - ly * sinTilt
    const y = centerY + lx * sinTilt + ly * cosTilt
    const depth = Math.sin(angle)

    let enter = 1
    if (!reduced.value) {
      // 论文卡片在轨道显现后错峰进入，确保在登录场景转场前清晰可见
      const enterStart = t.orbit + (props.firstTime ? 80 : 20) + index * (props.firstTime ? 100 : 50)
      const enterWindow = props.firstTime ? 520 : 260
      enter = easeOutCubic((elapsed - enterStart) / enterWindow)
    }
    const scale = (0.8 + (depth + 1) * 0.07) * (0.86 + 0.14 * enter)
    const opacity = (0.58 + ((depth + 1) / 2) * 0.38) * enter
    const rotate = paper.tilt + depth * 2.2

    el.style.opacity = opacity.toFixed(3)
    el.style.zIndex = String(12 + Math.round(depth * 5))
    el.style.transform = `translate3d(${x.toFixed(2)}px, ${y.toFixed(2)}px, 0) translate(-50%, -50%) rotate(${rotate.toFixed(2)}deg) scale(${scale.toFixed(3)})`
  })
}

function applyParallax(): void {
  const overlay = overlayRef.value
  if (!overlay) {
    return
  }
  pointerCurrent.x += (pointerTarget.x - pointerCurrent.x) * 0.08
  pointerCurrent.y += (pointerTarget.y - pointerCurrent.y) * 0.08
  overlay.style.setProperty('--parallax-x', pointerCurrent.x.toFixed(3))
  overlay.style.setProperty('--parallax-y', pointerCurrent.y.toFixed(3))
}

function frame(now: number): void {
  if (finished) {
    return
  }
  if (document.visibilityState !== 'visible') {
    lastTs = now
    raf = requestAnimationFrame(frame)
    return
  }
  if (!lastTs) {
    lastTs = now
  }
  const delta = Math.min(now - lastTs, 64)
  lastTs = now
  elapsed += delta
  orbitTime += delta

  const duration = props.firstTime ? FULL_TIMELINE.reveal : REPEAT_TIMELINE.reveal
  setPhase(phaseAt(elapsed))
  renderPapers()
  applyParallax()

  if (elapsed >= duration) {
    finish()
    return
  }
  raf = requestAnimationFrame(frame)
}

onMounted(() => {
  reduced.value = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  measure()
  resizeObserver = new ResizeObserver(() => {
    measure()
    renderPapers()
  })
  if (overlayRef.value) {
    resizeObserver.observe(overlayRef.value)
  }
  if (orbitSvgRef.value) {
    resizeObserver.observe(orbitSvgRef.value)
  }

  if (reduced.value) {
    // 减少动态效果：使用静态 Scientific Orbit 画面，仅短暂停留后进入登录场景
    phase.value = 'elements'
    renderPapers()
    staticTimer = window.setTimeout(finish, STATIC_DURATION)
    return
  }

  window.addEventListener('pointermove', handlePointerMove, { passive: true })
  document.addEventListener('mouseleave', handlePointerLeave)
  window.addEventListener('blur', handlePointerLeave)
  if (!props.firstTime) {
    window.addEventListener('keydown', handleKeydown)
  }
  raf = requestAnimationFrame(frame)
})

onErrorCaptured(() => {
  finish()
  return false
})

onBeforeUnmount(() => {
  stopLoop()
  if (staticTimer !== undefined) {
    window.clearTimeout(staticTimer)
  }
  resizeObserver?.disconnect()
  resizeObserver = null
  window.removeEventListener('pointermove', handlePointerMove)
  document.removeEventListener('mouseleave', handlePointerLeave)
  window.removeEventListener('blur', handlePointerLeave)
  window.removeEventListener('keydown', handleKeydown)
})
</script>

<template>
  <div
    ref="overlayRef"
    class="opening"
    :class="rootClass"
    data-feature="auth.opening"
    role="region"
    aria-label="ResearchOS 开屏动画"
  >
    <div class="opening-bg" aria-hidden="true">
      <span class="opening-glow opening-glow-a"></span>
      <span class="opening-glow opening-glow-b"></span>
    </div>

    <button v-if="!firstTime" type="button" class="opening-skip" @click="skip">跳过</button>

    <!-- 第一阶段：品牌 Logo 淡入并淡出 -->
    <div class="opening-logo" aria-hidden="true">
      <span class="opening-logo-mark">KG</span>
      <div class="opening-logo-text">
        <span class="opening-logo-name">Knowledge Galaxy</span>
        <span class="opening-logo-eyebrow">RESEARCH OS</span>
      </div>
    </div>

    <!-- 第二至四阶段：双层椭圆轨道、论文卡片、知识节点与关系标签 -->
    <div class="opening-stage" aria-hidden="true">
      <div class="opening-orbit-layer">
        <svg
          ref="orbitSvgRef"
          class="opening-orbit-svg"
          viewBox="0 0 1400 800"
          preserveAspectRatio="none"
          fill="none"
          xmlns="http://www.w3.org/2000/svg"
        >
          <ellipse
            class="orbit-stroke orbit-stroke-outer"
            cx="700"
            cy="400"
            rx="640"
            ry="290"
            transform="rotate(18 700 400)"
            pathLength="1"
          />
          <ellipse
            class="orbit-stroke orbit-stroke-outer-dash"
            cx="700"
            cy="400"
            rx="672"
            ry="318"
            transform="rotate(18 700 400)"
            pathLength="1"
          />
          <ellipse
            class="orbit-stroke orbit-stroke-inner"
            cx="700"
            cy="400"
            rx="420"
            ry="175"
            transform="rotate(-14 700 400)"
            pathLength="1"
          />
        </svg>

        <div
          v-for="(paper, index) in DEMO_PAPERS"
          :key="paper.id"
          :ref="(el) => setPaperRef(el, index)"
          class="paper-slot"
          :class="`paper-slot-${index}`"
        >
          <PaperPreviewCard :paper="paper" />
        </div>
      </div>

      <div class="opening-node-layer">
        <svg
          class="opening-node-svg"
          viewBox="0 0 1400 800"
          preserveAspectRatio="none"
          fill="none"
          xmlns="http://www.w3.org/2000/svg"
        >
          <g class="relation-lines">
            <line x1="658" y1="230" x2="1108" y2="298" />
            <line x1="1108" y1="298" x2="742" y2="570" />
            <line x1="742" y1="570" x2="292" y2="502" />
            <line x1="292" y1="502" x2="658" y2="230" />
          </g>

          <g class="relation-label relation-label-a">
            <text x="878" y="238">PROPOSES</text>
          </g>
          <g class="relation-label relation-label-b">
            <text x="1012" y="432">USES</text>
          </g>
          <g class="relation-label relation-label-c">
            <text x="892" y="558">EVALUATED_ON</text>
          </g>
          <g class="relation-label relation-label-d">
            <text x="468" y="382">IMPROVES</text>
          </g>

          <g class="node-group node-group-a" style="--node-index: 0">
            <circle class="node-pulse" cx="658" cy="230" r="15" fill="var(--ros-node-background, #6685a5)" />
            <circle class="node-core" cx="658" cy="230" r="5.5" fill="var(--ros-node-background, #6685a5)" />
            <text class="node-label" x="658" y="256">研究问题</text>
          </g>
          <g class="node-group node-group-b" style="--node-index: 1">
            <circle class="node-pulse" cx="1108" cy="298" r="15" fill="var(--ros-node-method, #5b8c78)" />
            <circle class="node-core" cx="1108" cy="298" r="5.5" fill="var(--ros-node-method, #5b8c78)" />
            <text class="node-label" x="1108" y="324">研究方法</text>
          </g>
          <g class="node-group node-group-c" style="--node-index: 2">
            <circle class="node-pulse" cx="742" cy="570" r="15" fill="var(--ros-node-result, #b18a5b)" />
            <circle class="node-core" cx="742" cy="570" r="5.5" fill="var(--ros-node-result, #b18a5b)" />
            <text class="node-label" x="742" y="596">实验结果</text>
          </g>
          <g class="node-group node-group-d" style="--node-index: 3">
            <circle class="node-pulse" cx="292" cy="502" r="15" fill="var(--ros-node-gap, #8276a6)" />
            <circle class="node-core" cx="292" cy="502" r="5.5" fill="var(--ros-node-gap, #8276a6)" />
            <text class="node-label" x="292" y="528">不足与局限</text>
          </g>
        </svg>
      </div>
    </div>

    <footer class="opening-foot" aria-hidden="true">
      <span>文献 · 知识 · 证据，让科研脉络清晰可见</span>
    </footer>
  </div>
</template>

<style scoped>
.opening {
  position: fixed;
  inset: 0;
  z-index: 60;
  overflow: hidden;
  background:
    radial-gradient(1100px 720px at 14% 10%, rgba(113, 142, 175, 0.16), transparent 62%),
    radial-gradient(900px 660px at 86% 88%, rgba(148, 134, 182, 0.12), transparent 66%),
    radial-gradient(760px 520px at 50% 46%, rgba(255, 255, 255, 0.92), transparent 72%),
    var(--ros-bg, #f4f6f9);
  opacity: 1;
  transition: opacity 600ms cubic-bezier(0.22, 1, 0.36, 1);
}

.opening.is-repeat {
  transition-duration: 320ms;
}

.opening.phase-reveal {
  opacity: 0;
  pointer-events: none;
}

.opening.is-reduced {
  transition: none;
}

.opening-bg {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.opening-glow {
  position: absolute;
  border-radius: 50%;
  filter: blur(12px);
}

.opening-glow-a {
  top: -14%;
  left: -8%;
  width: 46vw;
  height: 46vw;
  max-width: 640px;
  max-height: 640px;
  background: radial-gradient(circle, rgba(113, 142, 175, 0.15), transparent 68%);
}

.opening-glow-b {
  right: -10%;
  bottom: -16%;
  width: 42vw;
  height: 42vw;
  max-width: 600px;
  max-height: 600px;
  background: radial-gradient(circle, rgba(148, 134, 182, 0.13), transparent 68%);
}

.opening-skip {
  position: absolute;
  top: 28px;
  right: 32px;
  z-index: 8;
  padding: 7px 16px;
  font-family: inherit;
  font-size: 12px;
  color: var(--ros-text-secondary, #778397);
  cursor: pointer;
  background-color: rgba(255, 255, 255, 0.86);
  border: 1px solid var(--ros-border, #e5e9f0);
  border-radius: 999px;
  backdrop-filter: blur(8px);
  transition:
    color 160ms ease,
    border-color 160ms ease;
}

.opening-skip:hover {
  color: var(--ros-primary, #718eaf);
  border-color: var(--ros-border-strong, #c7d4e3);
}

/* 品牌 Logo：仅第一阶段可见 */
.opening-logo {
  position: absolute;
  top: 50%;
  left: 50%;
  z-index: 6;
  display: flex;
  align-items: center;
  gap: 14px;
  pointer-events: none;
  opacity: 0;
  transform: translate(-50%, -50%) scale(0.96);
  transition:
    opacity 420ms ease,
    transform 520ms cubic-bezier(0.22, 1, 0.36, 1);
}

.opening-logo-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 48px;
  height: 48px;
  font-family: var(--font-family-display);
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 0.04em;
  color: #ffffff;
  background-color: var(--ros-primary, #718eaf);
  border-radius: 13px;
  box-shadow: 0 10px 24px rgba(113, 142, 175, 0.24);
}

.opening-logo-text {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.opening-logo-name {
  font-family: var(--font-family-display);
  font-size: 28px;
  font-weight: 700;
  line-height: 1.1;
  letter-spacing: -0.015em;
  color: var(--ros-text-primary, #293548);
}

.opening-logo-eyebrow {
  font-family: var(--font-family-mono);
  font-size: 11px;
  letter-spacing: 0.2em;
  color: var(--ros-text-muted, #a0aaba);
}

.opening.phase-logo .opening-logo {
  opacity: 1;
  transform: translate(-50%, -50%) scale(1);
}

.opening.phase-orbit .opening-logo,
.opening.phase-elements .opening-logo,
.opening.phase-reveal .opening-logo {
  opacity: 0;
  transform: translate(-50%, -52%) scale(1.02);
}

.opening-stage {
  position: absolute;
  inset: 0;
}

.opening-orbit-layer {
  position: absolute;
  inset: 0;
  transform: translate3d(
    calc(var(--parallax-x, 0) * 8px),
    calc(var(--parallax-y, 0) * 6px),
    0
  );
  transition: transform 180ms linear;
}

.opening-node-layer {
  position: absolute;
  inset: 0;
  opacity: 0;
  transform: translate3d(
    calc(var(--parallax-x, 0) * 4px),
    calc(var(--parallax-y, 0) * 3px),
    0
  );
  transition:
    opacity 600ms ease,
    transform 180ms linear;
}

.opening.phase-elements .opening-node-layer,
.opening.phase-reveal .opening-node-layer {
  opacity: 1;
}

.opening.is-reduced .opening-node-layer {
  opacity: 1;
}

.opening-orbit-svg {
  position: absolute;
  top: 50%;
  left: 50%;
  width: min(96vw, 1440px);
  height: min(84vh, 820px);
  overflow: visible;
  transform: translate(-50%, -50%);
}

.orbit-stroke {
  stroke-dasharray: 1;
  stroke-dashoffset: 1;
  transition: stroke-dashoffset 900ms cubic-bezier(0.22, 1, 0.36, 1);
}

.orbit-stroke-outer {
  stroke: rgba(113, 142, 175, 0.42);
  stroke-width: 1.6;
}

.orbit-stroke-outer-dash {
  stroke: rgba(148, 134, 182, 0.26);
  stroke-width: 1.2;
  stroke-dasharray: 1;
  opacity: 0.7;
}

.orbit-stroke-inner {
  stroke: rgba(113, 142, 175, 0.32);
  stroke-width: 1.3;
}

.opening.phase-orbit .orbit-stroke,
.opening.phase-elements .orbit-stroke,
.opening.phase-reveal .orbit-stroke {
  stroke-dashoffset: 0;
}

.opening.phase-orbit .orbit-stroke-outer-dash,
.opening.phase-elements .orbit-stroke-outer-dash,
.opening.phase-reveal .orbit-stroke-outer-dash {
  transition-delay: 120ms;
}

.opening.is-reduced .orbit-stroke {
  stroke-dashoffset: 0;
  transition: none;
}

/* 论文卡片槽位：位置由 JS 沿外层椭圆轨道实时计算 */
.paper-slot {
  position: absolute;
  top: 0;
  left: 0;
  width: clamp(132px, 12.2vw, 190px);
  height: clamp(176px, 16.3vw, 252px);
  opacity: 0;
  will-change: transform, opacity;
  transform-origin: center;
}

.opening-node-svg {
  position: absolute;
  top: 50%;
  left: 50%;
  width: min(96vw, 1440px);
  height: min(84vh, 820px);
  overflow: visible;
  transform: translate(-50%, -50%);
}

.relation-lines line {
  stroke: rgba(132, 156, 184, 0.42);
  stroke-width: 1.1;
  stroke-dasharray: 4 5;
  opacity: 0;
  transition: opacity 700ms ease 260ms;
}

.opening.phase-elements .relation-lines line,
.opening.phase-reveal .relation-lines line,
.opening.is-reduced .relation-lines line {
  opacity: 1;
}

.relation-label {
  opacity: 0;
  transition: opacity 600ms ease;
}

.relation-label text {
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.12em;
  text-anchor: middle;
  fill: #7b8ca3;
  stroke: rgba(255, 255, 255, 0.88);
  stroke-width: 3;
  paint-order: stroke;
}

.opening.phase-elements .relation-label,
.opening.phase-reveal .relation-label,
.opening.is-reduced .relation-label {
  opacity: 1;
}

.relation-label-a {
  transition-delay: 360ms;
}

.relation-label-b {
  transition-delay: 520ms;
}

.relation-label-c {
  transition-delay: 680ms;
}

.relation-label-d {
  transition-delay: 840ms;
}

.node-group {
  opacity: 0;
  transform-box: fill-box;
  transform-origin: center;
  transform: scale(0.86);
  transition:
    opacity 520ms ease,
    transform 520ms cubic-bezier(0.22, 1, 0.36, 1);
  transition-delay: calc(var(--node-index, 0) * 140ms + 120ms);
}

.opening.phase-elements .node-group,
.opening.phase-reveal .node-group,
.opening.is-reduced .node-group {
  opacity: 1;
  transform: scale(1);
}

.node-pulse {
  opacity: 0.2;
  animation: node-breathe 7.5s ease-in-out infinite alternate;
}

.node-group-b .node-pulse {
  animation-delay: -2.4s;
}

.node-group-c .node-pulse {
  animation-delay: -4.8s;
}

.node-group-d .node-pulse {
  animation-delay: -6.2s;
}

@keyframes node-breathe {
  from {
    opacity: 0.14;
    transform: scale(0.9);
  }

  to {
    opacity: 0.36;
    transform: scale(1.12);
  }
}

.node-label {
  font-family: var(--font-family-base);
  font-size: 11px;
  font-weight: 500;
  text-anchor: middle;
  fill: #4f6076;
  stroke: rgba(255, 255, 255, 0.9);
  stroke-width: 3.5;
  paint-order: stroke;
}

.opening-foot {
  position: absolute;
  bottom: 26px;
  left: 50%;
  z-index: 5;
  font-size: 11px;
  letter-spacing: 0.06em;
  color: var(--ros-text-secondary, #778397);
  pointer-events: none;
  opacity: 0;
  transform: translateX(-50%);
  transition: opacity 600ms ease 200ms;
}

.opening.phase-elements .opening-foot,
.opening.phase-reveal .opening-foot,
.opening.is-reduced .opening-foot {
  opacity: 0.85;
}

.opening.is-reduced .opening-logo {
  display: flex;
  opacity: 1;
  transform: translate(-50%, -50%);
}

.opening.is-reduced .paper-slot,
.opening.is-reduced .node-group,
.opening.is-reduced .relation-label,
.opening.is-reduced .relation-lines line,
.opening.is-reduced .orbit-stroke {
  transition: none;
  animation: none;
}

@media (max-width: 1199px) {
  .paper-slot-3 {
    display: none;
  }
}

@media (max-width: 767px) {
  .paper-slot-2,
  .paper-slot-3 {
    display: none;
  }

  .relation-label-c,
  .relation-label-d {
    display: none;
  }

  .opening-skip {
    top: 18px;
    right: 16px;
  }

  .opening-logo-name {
    font-size: 22px;
  }

  .opening-orbit-svg,
  .opening-node-svg {
    width: 140vw;
    height: 76vh;
  }

  .opening-foot {
    bottom: 18px;
    width: 100%;
    padding: 0 16px;
    text-align: center;
  }
}

@media (prefers-reduced-motion: reduce) {
  .opening *,
  .opening *::before,
  .opening *::after {
    animation: none !important;
    transition: none !important;
  }
}
</style>
