<script setup lang="ts">
import { computed } from 'vue'

interface Props {
  visible: boolean
  title: string
  width?: string
  saving?: boolean
  submitLabel?: string
}

const props = withDefaults(defineProps<Props>(), {
  width: 'min(760px, 92vw)',
  saving: false,
  submitLabel: '保存',
})

const emit = defineEmits<{
  'update:visible': [value: boolean]
  submit: []
}>()

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    :title="title"
    :width="width"
    top="6vh"
    :close-on-click-modal="false"
    append-to-body
  >
    <slot />
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="emit('submit')">
        {{ submitLabel }}
      </el-button>
    </template>
  </el-dialog>
</template>
