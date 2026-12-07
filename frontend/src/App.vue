<script setup lang="ts">
import { onErrorCaptured, ref } from 'vue'
import { RouterView } from 'vue-router'

/** 全局错误边界：渲染异常时展示兜底页而不是整页白屏 */
const errorMessage = ref('')

onErrorCaptured((error) => {
  errorMessage.value = error instanceof Error ? error.message : '页面渲染出现未知异常'
  console.error('[global-error]', error)
  return false
})

function reload(): void {
  window.location.reload()
}
</script>

<template>
  <div v-if="errorMessage" class="global-error">
    <el-result icon="error" title="页面出现异常" :sub-title="errorMessage">
      <template #extra>
        <el-button type="primary" @click="reload">重新加载</el-button>
      </template>
    </el-result>
  </div>
  <RouterView v-else />
</template>

<style scoped>
.global-error {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  background-color: var(--color-bg-page);
}
</style>
