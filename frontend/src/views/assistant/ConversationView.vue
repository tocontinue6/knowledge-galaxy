<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ChatWorkspace from './components/ChatWorkspace.vue'

const route = useRoute()
const router = useRouter()

const conversationId = computed(() => Number(route.params.conversationId ?? 0) || undefined)

function handleSelect(id: number): void {
  void router.push({ name: 'assistant-conversation', params: { conversationId: id } })
}
</script>

<template>
  <ChatWorkspace :conversation-id="conversationId" @select-conversation="handleSelect" />
</template>
