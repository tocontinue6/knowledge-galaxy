<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ChatWorkspace from './components/ChatWorkspace.vue'

const route = useRoute()
const router = useRouter()

/** 路由中的会话编号；空表示直接进入项目对话 */
const conversationId = computed(() => Number(route.params.conversationId ?? 0) || undefined)

function handleSelect(id: number): void {
  void router.push({ name: 'assistant-conversation', params: { conversationId: id } })
}
</script>

<template>
  <ChatWorkspace
    mode="page"
    :conversation-id="conversationId"
    @select-conversation="handleSelect"
  />
</template>
