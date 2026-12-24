<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { RouterView } from 'vue-router'
import OpeningSequence from '@/components/auth/opening/OpeningSequence.vue'

const OPENING_SEEN_KEY = 'researchos.opening.seen'

function readOpeningSeen(): boolean {
  try {
    return window.localStorage.getItem(OPENING_SEEN_KEY) === '1'
  } catch {
    return false
  }
}

const openingVisible = ref(true)
const openingFirstTime = ref(!readOpeningSeen())
const openingRevealed = ref(false)
const openingDone = ref(false)

function handleOpeningReveal(): void {
  openingRevealed.value = true
}

function handleOpeningFinished(): void {
  try {
    window.localStorage.setItem(OPENING_SEEN_KEY, '1')
  } catch {
    // 本地存储不可用时不影响进入登录页
  }
  openingVisible.value = false
  openingRevealed.value = true
  openingDone.value = true
}

interface DriftParticle {
  x: number
  y: number
  vx: number
  vy: number
  homeX: number
  homeY: number
  radius: number
  color: string
  baseAlpha: number
  phase: number
  drift: number
}

interface TrailParticle {
  x: number
  y: number
  vx: number
  vy: number
  life: number
  maxLife: number
  radius: number
  color: string
}

const PARTICLE_COLORS = ['113, 142, 175', '148, 134, 182', '161, 187, 192']
const LINK_DISTANCE = 134
const POINTER_RADIUS = 204
const BRAND_PROXIMITY_RADIUS = 140

const brandChars = Array.from('Knowledge Galaxy')
const brandNameRef = ref<HTMLElement | null>(null)
const particleCanvas = ref<HTMLCanvasElement | null>(null)
let cleanup: (() => void) | null = null
let brandCleanup: (() => void) | null = null

onMounted(() => {
  const canvasEl = particleCanvas.value
  if (!canvasEl) {
    return
  }
  const rawCtx = canvasEl.getContext('2d')
  if (!rawCtx) {
    return
  }
  const canvas: HTMLCanvasElement = canvasEl
  const ctx: CanvasRenderingContext2D = rawCtx

  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  const pointer = { x: -9999, y: -9999, active: false }
  let width = 0
  let height = 0
  let particles: DriftParticle[] = []
  let trail: TrailParticle[] = []
  let raf = 0
  let lastTime = 0
  let lastTrailAt = 0

  function createParticle(): DriftParticle {
    const roll = Math.random()
    const color =
      roll < 0.5 ? PARTICLE_COLORS[0] : roll < 0.84 ? PARTICLE_COLORS[1] : PARTICLE_COLORS[2]
    const x = Math.random() * width
    const y = Math.random() * height
    return {
      x,
      y,
      vx: 0,
      vy: 0,
      homeX: x,
      homeY: y,
      radius: 1.7 + Math.random() * 2.3,
      color,
      baseAlpha: 0.36 + Math.random() * 0.3,
      phase: Math.random() * Math.PI * 2,
      drift: 0.5 + Math.random() * 0.8,
    }
  }

  function initParticles(): void {
    const count = Math.round(Math.min(130, Math.max(48, (width * height) / 15000)))
    particles = Array.from({ length: count }, createParticle)
    trail = []
  }

  function drawHalo(x: number, y: number): void {
    const radius = 190
    const gradient = ctx.createRadialGradient(x, y, 0, x, y, radius)
    gradient.addColorStop(0, 'rgba(148, 134, 182, 0.2)')
    gradient.addColorStop(0.45, 'rgba(113, 142, 175, 0.085)')
    gradient.addColorStop(1, 'rgba(113, 142, 175, 0)')
    ctx.fillStyle = gradient
    ctx.fillRect(x - radius, y - radius, radius * 2, radius * 2)
  }

  function drawFrame(time: number, dt: number): void {
    const step = Math.min(dt, 32) / 16.667
    ctx.clearRect(0, 0, width, height)

    if (pointer.active) {
      drawHalo(pointer.x, pointer.y)
    }

    // 缓慢漂浮的星尘：以初始位置为锚点，叠加柔和噪声漂移与鼠标引力
    for (const particle of particles) {
      const homeX = particle.homeX + Math.sin(time * 0.00018 * particle.drift + particle.phase) * 16
      const homeY =
        particle.homeY + Math.cos(time * 0.00015 * particle.drift + particle.phase * 1.3) * 12
      particle.vx += (homeX - particle.x) * 0.0022 * step
      particle.vy += (homeY - particle.y) * 0.0022 * step

      if (pointer.active) {
        const dx = pointer.x - particle.x
        const dy = pointer.y - particle.y
        const distance = Math.hypot(dx, dy)
        if (distance > 0.1 && distance < POINTER_RADIUS) {
          const falloff = 1 - distance / POINTER_RADIUS
          if (distance < 38) {
            particle.vx -= (dx / distance) * 0.02 * falloff * step
            particle.vy -= (dy / distance) * 0.02 * falloff * step
          } else {
            particle.vx += (dx / distance) * 0.013 * falloff * step
            particle.vy += (dy / distance) * 0.013 * falloff * step
          }
        }
      }

      const damping = Math.pow(0.94, step)
      particle.vx *= damping
      particle.vy *= damping
      const speed = Math.hypot(particle.vx, particle.vy)
      if (speed > 2.2) {
        particle.vx = (particle.vx / speed) * 2.2
        particle.vy = (particle.vy / speed) * 2.2
      }
      particle.x += particle.vx * step
      particle.y += particle.vy * step
    }

    // 鼠标拖尾星尘
    for (let index = trail.length - 1; index >= 0; index -= 1) {
      const dot = trail[index]
      dot.life -= dt
      if (dot.life <= 0) {
        trail.splice(index, 1)
        continue
      }
      dot.x += dot.vx * step
      dot.y += dot.vy * step
      dot.vx *= 0.97
      dot.vy *= 0.97
    }

    // 粒子之间的弱连线，形成星图质感
    ctx.lineWidth = 0.85
    for (let i = 0; i < particles.length; i += 1) {
      const a = particles[i]
      for (let j = i + 1; j < particles.length; j += 1) {
        const b = particles[j]
        const dx = a.x - b.x
        const dy = a.y - b.y
        const distanceSq = dx * dx + dy * dy
        if (distanceSq > LINK_DISTANCE * LINK_DISTANCE) {
          continue
        }
        const distance = Math.sqrt(distanceSq)
        const alpha = (1 - distance / LINK_DISTANCE) * 0.22
        if (alpha <= 0.01) {
          continue
        }
        ctx.strokeStyle = `rgba(132, 156, 184, ${alpha})`
        ctx.beginPath()
        ctx.moveTo(a.x, a.y)
        ctx.lineTo(b.x, b.y)
        ctx.stroke()
      }
    }

    // 鼠标与附近粒子的灰紫色牵引连线
    if (pointer.active) {
      ctx.lineWidth = 1
      for (const particle of particles) {
        const dx = pointer.x - particle.x
        const dy = pointer.y - particle.y
        const distance = Math.hypot(dx, dy)
        if (distance > POINTER_RADIUS) {
          continue
        }
        const alpha = (1 - distance / POINTER_RADIUS) * 0.48
        if (alpha <= 0.015) {
          continue
        }
        ctx.strokeStyle = `rgba(148, 134, 182, ${alpha})`
        ctx.beginPath()
        ctx.moveTo(pointer.x, pointer.y)
        ctx.lineTo(particle.x, particle.y)
        ctx.stroke()
      }
    }

    // 拖尾光点
    for (const dot of trail) {
      const progress = dot.life / dot.maxLife
      const alpha = progress * 0.72
      ctx.fillStyle = `rgba(${dot.color}, ${alpha})`
      ctx.beginPath()
      ctx.arc(dot.x, dot.y, dot.radius * (0.45 + progress * 0.85), 0, Math.PI * 2)
      ctx.fill()
    }

    // 星尘本体
    for (const particle of particles) {
      let boost = 0
      if (pointer.active) {
        const distance = Math.hypot(pointer.x - particle.x, pointer.y - particle.y)
        boost = Math.max(0, 1 - distance / (POINTER_RADIUS * 0.85))
      }
      const alpha = Math.min(0.95, particle.baseAlpha + boost * 0.34)
      ctx.fillStyle = `rgba(${particle.color}, ${alpha})`
      ctx.beginPath()
      ctx.arc(particle.x, particle.y, particle.radius + boost * 1.1, 0, Math.PI * 2)
      ctx.fill()
    }
  }

  function animate(time: number): void {
    if (!openingDone.value) {
      lastTime = 0
      raf = requestAnimationFrame(animate)
      return
    }
    if (document.visibilityState !== 'visible') {
      lastTime = 0
      raf = requestAnimationFrame(animate)
      return
    }
    const dt = lastTime ? time - lastTime : 16.667
    lastTime = time
    drawFrame(time, dt)
    raf = requestAnimationFrame(animate)
  }

  function handlePointerMove(event: PointerEvent): void {
    if (!openingDone.value) {
      return
    }
    const rect = canvas.getBoundingClientRect()
    pointer.x = event.clientX - rect.left
    pointer.y = event.clientY - rect.top
    pointer.active = true

    const now = performance.now()
    const moved = trail.length > 0 ? Math.hypot(pointer.x - trail[trail.length - 1].x, pointer.y - trail[trail.length - 1].y) : 99
    if (now - lastTrailAt < 22 && moved < 4) {
      return
    }
    lastTrailAt = now
    if (trail.length >= 68) {
      trail.shift()
    }
    const prefersCool = Math.random() < 0.62
    trail.push({
      x: pointer.x + (Math.random() - 0.5) * 9,
      y: pointer.y + (Math.random() - 0.5) * 9,
      vx: (Math.random() - 0.5) * 0.5,
      vy: -0.1 - Math.random() * 0.5,
      life: 860 + Math.random() * 600,
      maxLife: 860 + Math.random() * 600,
      radius: 1.3 + Math.random() * 1.9,
      color: prefersCool ? PARTICLE_COLORS[1] : PARTICLE_COLORS[0],
    })
  }

  function handlePointerLeave(): void {
    pointer.active = false
  }

  function resize(): void {
    const rect = canvas.getBoundingClientRect()
    width = rect.width
    height = rect.height
    const dpr = Math.min(window.devicePixelRatio || 1, 2)
    canvas.width = Math.max(1, Math.round(width * dpr))
    canvas.height = Math.max(1, Math.round(height * dpr))
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
    initParticles()
    if (reduceMotion) {
      drawFrame(0, 16.667)
    }
  }

  resize()

  const resizeObserver = new ResizeObserver(resize)
  resizeObserver.observe(canvas)

  if (!reduceMotion) {
    window.addEventListener('pointermove', handlePointerMove, { passive: true })
    document.addEventListener('mouseleave', handlePointerLeave)
    window.addEventListener('blur', handlePointerLeave)
    raf = requestAnimationFrame(animate)
  }

  cleanup = () => {
    cancelAnimationFrame(raf)
    resizeObserver.disconnect()
    window.removeEventListener('pointermove', handlePointerMove)
    document.removeEventListener('mouseleave', handlePointerLeave)
    window.removeEventListener('blur', handlePointerLeave)
  }
})

onMounted(() => {
  const titleEl = brandNameRef.value
  if (!titleEl || window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    return
  }
  const letters = Array.from(titleEl.querySelectorAll<HTMLElement>('.brand-letter'))
  let centers: Array<{ el: HTMLElement; x: number; y: number }> = []
  let pointerX = -9999
  let pointerY = -9999
  let pointerActive = false
  let raf = 0
  let needsReset = false

  function measure(): void {
    centers = letters.map((el) => {
      const rect = el.getBoundingClientRect()
      return { el, x: rect.left + rect.width / 2, y: rect.top + rect.height / 2 }
    })
  }

  function resetLetters(): void {
    for (const item of centers) {
      item.el.style.transform = ''
    }
    needsReset = false
  }

  function apply(): void {
    raf = 0
    if (!pointerActive) {
      if (needsReset) {
        resetLetters()
      }
      return
    }
    for (const item of centers) {
      const dx = pointerX - item.x
      const dy = pointerY - item.y
      const distance = Math.hypot(dx, dy * 0.85)
      if (distance >= BRAND_PROXIMITY_RADIUS) {
        if (item.el.style.transform) {
          item.el.style.transform = ''
        }
        continue
      }
      // 靠近的字母被"吸起"并产生弹性缩放、倾斜，离开后回正
      const influence = Math.pow(1 - distance / BRAND_PROXIMITY_RADIUS, 1.5)
      const nx = dx / BRAND_PROXIMITY_RADIUS
      const translateX = -nx * influence * 5
      const translateY = -influence * 8
      const rotate = nx * influence * 10
      const skewX = -nx * influence * 8
      const scaleX = 1 + influence * 0.3
      const scaleY = 1 + influence * 0.22
      item.el.style.transform = `translate3d(${translateX.toFixed(2)}px, ${translateY.toFixed(2)}px, 0) rotate(${rotate.toFixed(2)}deg) skewX(${skewX.toFixed(2)}deg) scale(${scaleX.toFixed(3)}, ${scaleY.toFixed(3)})`
      needsReset = true
    }
  }

  function scheduleApply(): void {
    if (!raf) {
      raf = requestAnimationFrame(apply)
    }
  }

  function handleMove(event: PointerEvent): void {
    if (!openingDone.value) {
      return
    }
    pointerX = event.clientX
    pointerY = event.clientY
    pointerActive = true
    scheduleApply()
  }

  function handleLeave(): void {
    pointerActive = false
    scheduleApply()
  }

  function handleResize(): void {
    measure()
    scheduleApply()
  }

  measure()
  window.addEventListener('pointermove', handleMove, { passive: true })
  window.addEventListener('resize', handleResize)
  window.addEventListener('scroll', handleResize, { passive: true })
  document.addEventListener('mouseleave', handleLeave)
  window.addEventListener('blur', handleLeave)
  if (document.fonts?.ready) {
    document.fonts.ready.then(handleResize).catch(() => {})
  }

  brandCleanup = () => {
    if (raf) {
      cancelAnimationFrame(raf)
    }
    window.removeEventListener('pointermove', handleMove)
    window.removeEventListener('resize', handleResize)
    window.removeEventListener('scroll', handleResize)
    document.removeEventListener('mouseleave', handleLeave)
    window.removeEventListener('blur', handleLeave)
    resetLetters()
  }
})

onBeforeUnmount(() => {
  cleanup?.()
  cleanup = null
  brandCleanup?.()
  brandCleanup = null
})
</script>

<template>
  <div
    class="auth-layout"
    :class="{ 'is-opening': !openingDone, 'is-revealed': openingRevealed }"
  >
    <OpeningSequence
      v-if="openingVisible"
      :first-time="openingFirstTime"
      @reveal="handleOpeningReveal"
      @finished="handleOpeningFinished"
    />

    <!-- 登录页背景：静态科研氛围 + 低对比度跟随星尘 -->
    <div class="auth-backdrop" aria-hidden="true">
      <div class="backdrop-glow backdrop-glow-blue"></div>
      <div class="backdrop-glow backdrop-glow-violet"></div>
      <div class="orbit orbit-outer"></div>
      <div class="orbit orbit-outer-dash"></div>
      <div class="orbit orbit-inner"></div>
      <div class="orbit-dot orbit-dot-a"></div>
      <div class="orbit-dot orbit-dot-b"></div>
      <div class="orbit-dot orbit-dot-c"></div>

      <div class="backdrop-dots backdrop-dots-tr"></div>
      <div class="backdrop-dots backdrop-dots-bl"></div>

      <!-- 卡通线描科研元素：低饱和填充 + 圆润描边，保持严谨但不呆板 -->
      <div class="illust illust-book">
        <svg viewBox="0 0 170 130" aria-hidden="true">
          <g stroke="#8fa2ba" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round">
            <path d="M20 38c24-11 47-9 65 4v60c-18-11-41-13-65-4z" fill="#ffffff" />
            <path d="M150 38c-24-11-47-9-65 4v60c18-11 41-13 65-4z" fill="#f7fafc" />
            <path d="M85 42v60" fill="none" />
          </g>
          <g fill="none" stroke="#c3d1e2" stroke-width="2" stroke-linecap="round">
            <path d="M34 55c9-3 18-3 27 1M34 68c9-3 18-3 27 1M34 81c7-2 14-2 21 0" />
            <path d="M109 56c9-4 18-4 27-1M109 69c9-4 18-4 27-1M109 82c7-3 14-3 21-1" />
          </g>
          <path
            d="M108 27v31l8-6 8 6V27"
            fill="#e8d8c6"
            stroke="#c9a98a"
            stroke-width="2"
            stroke-linejoin="round"
          />
          <path
            d="M140 14l3 8 8 3-8 3-3 8-3-8-8-3 8-3z"
            fill="#f0e2d2"
            stroke="#d6b79a"
            stroke-width="1.6"
            stroke-linejoin="round"
          />
          <path
            d="M26 16l2 5 5 2-5 2-2 5-2-5-5-2 5-2z"
            fill="#dbe7f1"
            stroke="#a9bfd5"
            stroke-width="1.4"
            stroke-linejoin="round"
          />
          <circle cx="155" cy="100" r="4" fill="#e2d6ef" stroke="#b7a8d1" stroke-width="1.6" />
        </svg>
      </div>

      <div class="illust illust-flask">
        <svg viewBox="0 0 150 170" aria-hidden="true">
          <g stroke="#8fa2ba" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round">
            <path
              d="M58 24h34v32l30 66c4.5 10-2.5 21-14 21H42c-11.5 0-18.5-11-14-21l30-66z"
              fill="#ffffff"
            />
            <path
              d="M40 108c12 7 22-4 34 0s20 4 32 0l12 20c3 4-1 9-8 9H36c-7 0-11-5-8-9z"
              fill="#e7f0eb"
              stroke="none"
            />
            <path d="M58 24v32M92 24v32" fill="none" />
            <rect x="50" y="12" width="50" height="11" rx="5.5" fill="#f0edf6" stroke-width="2.4" />
          </g>
          <path
            d="M52 96h46M100 68h14M104 82h10"
            fill="none"
            stroke="#b6c6d9"
            stroke-width="2"
            stroke-linecap="round"
          />
          <g fill="#ffffff" stroke="#9bb3c8" stroke-width="1.6">
            <circle cx="64" cy="116" r="4" />
            <circle cx="86" cy="126" r="5" />
            <circle cx="72" cy="140" r="3" />
          </g>
          <path
            d="M120 26l2.5 6.5 6.5 2.5-6.5 2.5-2.5 6.5-2.5-6.5-6.5-2.5 6.5-2.5z"
            fill="#efe3d3"
            stroke="#d6b79a"
            stroke-width="1.4"
            stroke-linejoin="round"
          />
          <circle cx="24" cy="62" r="3" fill="#e2d6ef" stroke="#b7a8d1" stroke-width="1.4" />
        </svg>
      </div>

      <div class="illust illust-chart">
        <svg viewBox="0 0 150 170" aria-hidden="true">
          <g stroke="#8fa2ba" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round">
            <rect x="22" y="30" width="106" height="122" rx="14" fill="#ffffff" />
            <rect x="52" y="18" width="46" height="22" rx="9" fill="#f0edf6" />
            <path d="M44 58h58" fill="none" stroke="#c7d4e3" stroke-width="3" />
            <path d="M44 72h40" fill="none" stroke="#c7d4e3" stroke-width="3" />
          </g>
          <g stroke-linecap="round">
            <rect x="42" y="112" width="12" height="26" rx="3" fill="#c9d9ea" stroke="#9fb6cf" stroke-width="1.6" />
            <rect x="60" y="98" width="12" height="40" rx="3" fill="#b8cde2" stroke="#9fb6cf" stroke-width="1.6" />
            <rect x="78" y="86" width="12" height="52" rx="3" fill="#d9cde9" stroke="#b7a8d1" stroke-width="1.6" />
            <rect x="96" y="102" width="12" height="36" rx="3" fill="#cbe2dc" stroke="#9bb9b0" stroke-width="1.6" />
          </g>
          <path
            d="M46 92l18-12 16 6 22-18"
            fill="none"
            stroke="#9486b6"
            stroke-width="2.6"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
          <circle cx="102" cy="68" r="4" fill="#ffffff" stroke="#9486b6" stroke-width="2.4" />
          <circle cx="126" cy="128" r="5" fill="#f0dcc2" stroke="#d6b79a" stroke-width="1.6" />
        </svg>
      </div>

      <div class="illust illust-micro">
        <svg viewBox="0 0 200 200" aria-hidden="true">
          <g stroke="#8fa2ba" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round">
            <path d="M132 160C160 144 166 112 142 88" fill="none" stroke="#b8c9dc" stroke-width="9" />
            <path d="M132 160C160 144 166 112 142 88" fill="none" stroke="#8fa2ba" stroke-width="2.6" />
            <path
              d="M48 166h104c8 0 12 8 7 14-4 5-11 7-18 7H59c-7 0-14-2-18-7-5-6-1-14 7-14z"
              fill="#e8eef5"
            />
            <rect x="52" y="124" width="80" height="13" rx="6.5" fill="#f0edf6" />
            <rect x="74" y="114" width="36" height="7" rx="3.5" fill="#f7efe5" />
            <ellipse cx="94" cy="152" rx="19" ry="8" fill="#e8f1f0" />
            <g transform="translate(0 8) rotate(14 118 74)">
              <rect x="103" y="16" width="30" height="15" rx="5" fill="#f0edf6" />
              <rect x="99" y="31" width="38" height="58" rx="11" fill="#ffffff" />
              <rect x="108" y="89" width="20" height="17" rx="6" fill="#e8f1f0" />
              <path d="M113 106h10" fill="none" />
              <path d="M110 42v26" fill="none" stroke="#dbe4ee" stroke-width="3.4" />
            </g>
            <circle cx="150" cy="132" r="9" fill="#e7f0eb" />
            <circle cx="150" cy="132" r="3" fill="#9fb7b0" />
          </g>
          <path
            d="M34 44l3 8 8 3-8 3-3 8-3-8-8-3 8-3z"
            fill="#efe3d3"
            stroke="#d6b79a"
            stroke-width="1.4"
            stroke-linejoin="round"
          />
          <circle cx="172" cy="64" r="4" fill="#e2d6ef" stroke="#b7a8d1" stroke-width="1.6" />
        </svg>
      </div>

      <span class="comic-tag comic-tag-a">n = 128</span>
      <span class="comic-tag comic-tag-b">R² = 0.96</span>
      <span class="comic-tag comic-tag-c">p &lt; 0.05</span>
    </div>
    <canvas ref="particleCanvas" class="particle-canvas" aria-hidden="true"></canvas>

    <header class="auth-brand">
      <div class="brand-row">
        <span class="brand-mark">KG</span>
        <div class="brand-text">
          <span ref="brandNameRef" class="brand-name" aria-label="Knowledge Galaxy">
            <span
              v-for="(char, index) in brandChars"
              :key="index"
              class="brand-letter"
              :class="{ 'is-space': char === ' ' }"
              aria-hidden="true"
            >{{ char === ' ' ? '\u00A0' : char }}</span>
          </span>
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
  background:
    radial-gradient(1200px 780px at 14% 8%, rgba(113, 142, 175, 0.16), transparent 62%),
    radial-gradient(980px 680px at 86% 86%, rgba(148, 134, 182, 0.13), transparent 66%),
    radial-gradient(780px 540px at 50% 46%, rgba(255, 255, 255, 0.9), transparent 72%),
    var(--ros-bg, var(--color-bg-page));
}

/* 低对比度背景：柔光 + 圆形轨道 + 卡通线描科研元素 */
.auth-backdrop {
  position: absolute;
  inset: 0;
  overflow: hidden;
  pointer-events: none;
  user-select: none;
}

.backdrop-glow {
  position: absolute;
  border-radius: 50%;
  filter: blur(10px);
}

.backdrop-glow-blue {
  top: -12%;
  left: -6%;
  width: 46vw;
  height: 46vw;
  max-width: 620px;
  max-height: 620px;
  background: radial-gradient(circle, rgba(113, 142, 175, 0.13), transparent 68%);
}

.backdrop-glow-violet {
  right: -8%;
  bottom: -14%;
  width: 42vw;
  height: 42vw;
  max-width: 580px;
  max-height: 580px;
  background: radial-gradient(circle, rgba(148, 134, 182, 0.11), transparent 68%);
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
  border-color: rgba(113, 142, 175, 0.2);
  box-shadow: 0 0 40px rgba(113, 142, 175, 0.05);
}

.orbit-outer-dash {
  width: 760px;
  height: 760px;
  border-color: rgba(148, 134, 182, 0.16);
  border-style: dashed;
  opacity: 0.5;
}

.orbit-inner {
  width: 460px;
  height: 460px;
  border-color: rgba(148, 134, 182, 0.16);
  opacity: 0.4;
}

.particle-canvas {
  position: absolute;
  inset: 0;
  z-index: 0;
  width: 100%;
  height: 100%;
  pointer-events: none;
}

.orbit-dot {
  position: absolute;
  width: 7px;
  height: 7px;
  background-color: var(--ros-primary-soft, var(--color-primary-soft));
  border: 1px solid rgba(148, 134, 182, 0.36);
  border-radius: 50%;
  box-shadow: 0 0 12px rgba(148, 134, 182, 0.22);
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

/* 漫画式网点纹理：只在角落轻微出现，增加手绘质感 */
.backdrop-dots {
  position: absolute;
  width: 230px;
  height: 230px;
  background-image: radial-gradient(rgba(113, 142, 175, 0.24) 1.1px, transparent 1.2px);
  background-size: 11px 11px;
  opacity: 0.5;
  -webkit-mask-image: radial-gradient(circle at center, #000 0%, transparent 72%);
  mask-image: radial-gradient(circle at center, #000 0%, transparent 72%);
}

.backdrop-dots-tr {
  top: 3%;
  right: 2%;
}

.backdrop-dots-bl {
  bottom: 2%;
  left: 1%;
}

/* 卡通线描科研插画：保持低饱和与轻微漂浮 */
.illust {
  position: absolute;
  opacity: 0.9;
  filter: drop-shadow(0 16px 26px rgba(41, 53, 72, 0.08));
  transform: rotate(var(--illust-rotate, 0deg));
  animation: auth-illust-float 9s ease-in-out infinite alternate;
}

.illust svg {
  display: block;
  width: 100%;
  height: auto;
  overflow: visible;
}

.illust-book {
  top: 7%;
  left: 4%;
  width: clamp(144px, 14.5vw, 204px);
  --illust-rotate: -6deg;
  animation-duration: 9.5s;
}

.illust-flask {
  top: 8%;
  right: 5%;
  width: clamp(122px, 12.5vw, 180px);
  --illust-rotate: 5deg;
  animation-duration: 8.5s;
  animation-delay: -2s;
}

.illust-chart {
  bottom: 7%;
  left: 7%;
  width: clamp(136px, 13.5vw, 190px);
  --illust-rotate: 4deg;
  animation-duration: 10s;
  animation-delay: -4s;
}

.illust-micro {
  right: 4%;
  bottom: 6%;
  width: clamp(158px, 15.5vw, 222px);
  --illust-rotate: -4deg;
  animation-duration: 9s;
  animation-delay: -1.5s;
}

@keyframes auth-illust-float {
  from {
    transform: rotate(var(--illust-rotate, 0deg)) translateY(0);
  }

  to {
    transform: rotate(var(--illust-rotate, 0deg)) translateY(-7px);
  }
}

/* 漫画小标签：用科研参数点缀，避免装饰过度 */
.comic-tag {
  position: absolute;
  padding: 4px 10px;
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.04em;
  color: #6d829d;
  background-color: rgba(255, 255, 255, 0.86);
  border: 1.5px solid #c9d6e5;
  border-radius: 999px;
  box-shadow: 0 6px 16px rgba(41, 53, 72, 0.06);
  transform: rotate(var(--tag-rotate, 0deg));
  animation: auth-tag-float 8.5s ease-in-out infinite alternate;
}

.comic-tag-a {
  bottom: 39%;
  left: 17%;
  --tag-rotate: -3deg;
}

.comic-tag-b {
  top: 35%;
  right: 6%;
  --tag-rotate: 2deg;
  animation-delay: -2.5s;
}

.comic-tag-c {
  right: 22%;
  bottom: 32%;
  --tag-rotate: -2deg;
  animation-delay: -4.5s;
}

@keyframes auth-tag-float {
  from {
    transform: rotate(var(--tag-rotate, 0deg)) translateY(0);
  }

  to {
    transform: rotate(var(--tag-rotate, 0deg)) translateY(-5px);
  }
}

.auth-brand {
  position: relative;
  z-index: 1;
  margin-bottom: 24px;
  text-align: center;
}

.brand-row {
  display: inline-flex;
  align-items: center;
  gap: 14px;
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  font-family: var(--font-family-display);
  font-size: 15px;
  font-weight: var(--font-weight-bold);
  letter-spacing: 0.04em;
  color: #ffffff;
  background-color: var(--ros-primary, var(--color-primary));
  border-radius: 12px;
}

.brand-text {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
}

.brand-name {
  font-family: var(--font-family-display);
  font-size: 26px;
  font-weight: var(--font-weight-bold);
  line-height: 1.12;
  letter-spacing: -0.015em;
  white-space: nowrap;
  color: var(--ros-text-primary, var(--color-text-primary));
}

.brand-letter {
  display: inline-block;
  transform-origin: 50% 85%;
  transition: transform 200ms cubic-bezier(0.22, 1, 0.36, 1);
  will-change: transform;
}

.brand-letter.is-space {
  width: 0.3em;
}

.brand-eyebrow {
  font-family: var(--font-family-mono);
  font-size: 11px;
  letter-spacing: 0.2em;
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

.auth-layout.is-revealed .auth-card {
  animation: auth-card-enter 560ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

@keyframes auth-card-enter {
  from {
    opacity: 0;
    transform: translateY(14px);
  }

  to {
    opacity: 1;
    transform: translateY(0);
  }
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

@media (max-width: 960px) {
  .illust,
  .comic-tag,
  .backdrop-dots {
    display: none;
  }
}

@media (max-width: 760px) {
  .brand-mark {
    width: 38px;
    height: 38px;
    font-size: 13px;
  }

  .brand-name {
    font-size: 22px;
  }

  .orbit-outer {
    width: 520px;
    height: 520px;
  }

  .orbit-outer-dash {
    width: 600px;
    height: 600px;
  }

  .orbit-inner {
    width: 360px;
    height: 360px;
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
