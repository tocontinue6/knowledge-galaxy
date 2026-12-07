<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { searchUsers } from '@/api/user'
import { createShare } from '@/api/share'
import { isApiError } from '@/request/error'
import type { UserDirectoryItem } from '@/types/user'
import type { SharePermission, ShareResourceType } from '@/types/share'

const props = defineProps<{
  visible: boolean
  resourceType: ShareResourceType
  resourceId: number
  resourceTitle: string
}>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  shared: []
}>()

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const keyword = ref('')
const options = ref<UserDirectoryItem[]>([])
const searching = ref(false)
const targetUserId = ref<number | null>(null)
const permission = ref<SharePermission>('VIEW')
const expiresAt = ref<string>('')
const note = ref('')
const submitting = ref(false)
const errorMessage = ref('')

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      keyword.value = ''
      options.value = []
      targetUserId.value = null
      permission.value = 'VIEW'
      expiresAt.value = ''
      note.value = ''
      errorMessage.value = ''
    }
  },
)

async function remoteSearch(query: string): Promise<void> {
  const trimmed = query.trim()
  if (!trimmed) {
    options.value = []
    return
  }
  searching.value = true
  try {
    options.value = await searchUsers(trimmed)
  } catch {
    options.value = []
  } finally {
    searching.value = false
  }
}

async function handleSubmit(): Promise<void> {
  if (!props.resourceId || submitting.value) {
    return
  }
  if (!targetUserId.value) {
    errorMessage.value = '请选择接收人'
    return
  }
  submitting.value = true
  errorMessage.value = ''
  try {
    await createShare({
      resourceType: props.resourceType,
      resourceId: props.resourceId,
      targetUserId: targetUserId.value,
      permission: permission.value,
      expiresAt: expiresAt.value || null,
      note: note.value.trim() || null,
    })
    ElMessage.success('已分享，接收人可在「与我分享」中查看只读快照')
    emit('shared')
    dialogVisible.value = false
  } catch (error) {
    errorMessage.value = isApiError(error) && error.message ? error.message : '分享失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog v-model="dialogVisible" title="定向分享" width="520px" :close-on-click-modal="false">
    <p class="dialog-desc">
      将「{{ resourceTitle || '当前资源' }}」以只读快照分享给指定用户，接收方不会获得原项目编辑权限。
    </p>

    <el-form label-position="top">
      <el-form-item label="接收人" required>
        <el-select
          v-model="targetUserId"
          class="full-width"
          filterable
          remote
          :remote-method="remoteSearch"
          :loading="searching"
          placeholder="输入昵称或邮箱搜索"
        >
          <el-option
            v-for="user in options"
            :key="user.id"
            :value="user.id"
            :label="`${user.displayName}（${user.email}）`"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="权限">
        <el-radio-group v-model="permission">
          <el-radio-button value="VIEW">只读</el-radio-button>
          <el-radio-button value="EDIT">可编辑</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="有效期">
        <el-date-picker
          v-model="expiresAt"
          type="datetime"
          class="full-width"
          value-format="YYYY-MM-DDTHH:mm:ss"
          placeholder="留空表示长期有效"
        />
      </el-form-item>
      <el-form-item label="分享备注">
        <el-input v-model="note" type="textarea" :rows="2" maxlength="500" show-word-limit />
      </el-form-item>
    </el-form>

    <el-alert
      v-if="errorMessage"
      :title="errorMessage"
      type="error"
      :closable="false"
      show-icon
    />

    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">确认分享</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.dialog-desc {
  margin: 0 0 var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.full-width {
  width: 100%;
}
</style>
