<script setup lang="ts">
import { useRouter } from 'vue-router'
import ChatWorkspace from './components/ChatWorkspace.vue'

const router = useRouter()

function handleSelect(conversationId: number): void {
  void router.push({ name: 'assistant-conversation', params: { conversationId } })
}
</script>

<template>
  <ChatWorkspace @select-conversation="handleSelect" />
</template>
