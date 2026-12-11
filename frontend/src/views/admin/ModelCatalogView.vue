<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createModelCatalog,
  deleteModelCatalog,
  fetchAdminModelCatalog,
  updateModelCatalog,
} from '@/api/modelCatalog'
import { isApiError } from '@/request/error'
import { AGENT_FEATURES } from '@/config/features'
import type { ModelCatalogInput, ModelCatalogItem } from '@/types/modelCatalog'
import StateWrapper from '@/components/common/StateWrapper.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

const rows = ref<ModelCatalogItem[]>([])
const loading = ref(true)
const errorMessage = ref('')
const saving = ref(false)
const updatingId = ref<number | null>(null)
const dialogVisible = ref(false)
const editingId = ref<number | null>(null)

/** 表单用「倍数」输入（1.00），提交时换算为万分比 */
const form = reactive({
  modelName: '',
  displayName: '',
  provider: 'deepseek',
  capabilityTags: '',
  contextLength: undefined as number | undefined,
  inputPricePer1k: undefined as number | undefined,
  outputPricePer1k: undefined as number | undefined,
  multiplier: 1,
  free: false,
  active: true,
  sortNo: 0,
  remark: '',
})

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function load(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    rows.value = await fetchAdminModelCatalog()
  } catch (error) {
    rows.value = []
    errorMessage.value = messageOf(error, '模型目录加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function resetForm(): void {
  editingId.value = null
  form.modelName = ''
  form.displayName = ''
  form.provider = 'deepseek'
  form.capabilityTags = ''
  form.contextLength = undefined
  form.inputPricePer1k = undefined
  form.outputPricePer1k = undefined
  form.multiplier = 1
  form.free = false
  form.active = true
  form.sortNo = 0
  form.remark = ''
}

function openCreate(): void {
  resetForm()
  dialogVisible.value = true
}

function openEdit(row: ModelCatalogItem): void {
  editingId.value = row.id
  form.modelName = row.modelName
  form.displayName = row.displayName
  form.provider = row.provider
  form.capabilityTags = row.capabilityTags ?? ''
  form.contextLength = row.contextLength ?? undefined
  form.inputPricePer1k = row.inputPricePer1k ?? undefined
  form.outputPricePer1k = row.outputPricePer1k ?? undefined
  form.multiplier = row.multiplierBp / 10000
  form.free = row.free
  form.active = row.active
  form.sortNo = row.sortNo
  form.remark = row.remark ?? ''
  dialogVisible.value = true
}

function payload(active: boolean): ModelCatalogInput {
  return {
    modelName: form.modelName.trim(),
    displayName: form.displayName.trim(),
    provider: form.provider.trim(),
    capabilityTags: form.capabilityTags.trim() || null,
    contextLength: form.contextLength ?? null,
    inputPricePer1k: form.inputPricePer1k ?? 0,
    outputPricePer1k: form.outputPricePer1k ?? 0,
    multiplierBp: Math.max(1, Math.round(form.multiplier * 10000)),
    free: form.free,
    active,
    sortNo: form.sortNo,
    remark: form.remark.trim() || null,
  }
}

function validate(): boolean {
  if (!form.modelName.trim() || !form.displayName.trim() || !form.provider.trim()) {
    ElMessage.warning('请填写模型 ID、展示名与供应商')
    return false
  }
  if (!(form.multiplier > 0)) {
    ElMessage.warning('倍率必须大于 0')
    return false
  }
  return true
}

async function submit(): Promise<void> {
  if (!validate()) {
    return
  }
  saving.value = true
  try {
    if (editingId.value === null) {
      await createModelCatalog(payload(form.active))
      ElMessage.success('目录条目已创建')
    } else {
      await updateModelCatalog(editingId.value, payload(form.active))
      ElMessage.success('目录条目已更新')
    }
    dialogVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(messageOf(error, '保存失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}

/** 启停直接复用更新接口，保留其余字段不变 */
async function toggleStatus(row: ModelCatalogItem): Promise<void> {
  updatingId.value = row.id
  try {
    await updateModelCatalog(row.id, {
      modelName: row.modelName,
      displayName: row.displayName,
      provider: row.provider,
      capabilityTags: row.capabilityTags,
      contextLength: row.contextLength,
      inputPricePer1k: row.inputPricePer1k,
      outputPricePer1k: row.outputPricePer1k,
      multiplierBp: row.multiplierBp,
      free: row.free,
      active: !row.active,
      sortNo: row.sortNo,
      remark: row.remark,
    })
    ElMessage.success(row.active ? '条目已停用' : '条目已启用')
    await load()
  } catch (error) {
    ElMessage.error(messageOf(error, '状态切换失败'))
  } finally {
    updatingId.value = null
  }
}

async function remove(row: ModelCatalogItem): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除目录条目「${row.displayName}」？删除后不再参与展示与计费。`, '删除目录条目', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await deleteModelCatalog(row.id)
    ElMessage.success('目录条目已删除')
    await load()
  } catch (error) {
    ElMessage.error(messageOf(error, '删除失败'))
  }
}

function multiplierText(bp: number): string {
  return `${(bp / 10000).toFixed(2)}x`
}

function priceText(micros: number | null): string {
  if (!micros) {
    return '¥0.0000'
  }
  return `¥${(micros / 1_000_000).toFixed(4)}`
}

onMounted(() => {
  void load()
})
</script>

<template>
  <section class="catalog-page" :data-feature="AGENT_FEATURES.modelCatalog">
    <header class="page-header">
      <div>
        <h2 class="page-title">平台模型目录</h2>
        <p class="page-desc">
          维护平台模型的展示信息、单价与倍率；用户侧模型面板按此展示倍率/免费标签，平台调用按此计费。
        </p>
      </div>
      <el-button type="primary" @click="openCreate">新增条目</el-button>
    </header>

    <StateWrapper :loading="loading" :error="errorMessage" :empty="false" @retry="load">
      <template #loading>
        <LoadingSkeleton :rows="4" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="load" />
      </template>

      <el-card shadow="never" class="catalog-card">
        <el-table :data="rows" size="small" row-key="id" empty-text="暂无目录条目">
          <el-table-column prop="modelName" label="模型 ID" min-width="150" show-overflow-tooltip />
          <el-table-column prop="displayName" label="展示名" min-width="130" />
          <el-table-column prop="provider" label="供应商" width="120" />
          <el-table-column label="倍率" width="80">
            <template #default="{ row }">{{ multiplierText(row.multiplierBp) }}</template>
          </el-table-column>
          <el-table-column label="输入单价" width="110">
            <template #default="{ row }">{{ priceText(row.inputPricePer1k) }}</template>
          </el-table-column>
          <el-table-column label="输出单价" width="110">
            <template #default="{ row }">{{ priceText(row.outputPricePer1k) }}</template>
          </el-table-column>
          <el-table-column label="免费" width="80">
            <template #default="{ row }">
              <el-tag v-if="row.free" size="small" type="success">限时免费</el-tag>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="当前平台" width="90">
            <template #default="{ row }">
              <el-tag v-if="row.current" size="small">当前</el-tag>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="80">
            <template #default="{ row }">
              <el-tag size="small" :type="row.active ? 'success' : 'info'">
                {{ row.active ? '启用' : '停用' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="180" fixed="right">
            <template #default="{ row }">
              <el-button link size="small" @click="openEdit(row)">编辑</el-button>
              <el-button
                link
                size="small"
                :loading="updatingId === row.id"
                @click="toggleStatus(row)"
              >
                {{ row.active ? '停用' : '启用' }}
              </el-button>
              <el-button link size="small" type="danger" @click="remove(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </StateWrapper>

    <el-dialog
      v-model="dialogVisible"
      :title="editingId === null ? '新增目录条目' : '编辑目录条目'"
      width="560px"
      :close-on-click-modal="false"
    >
      <el-form label-width="96px" label-position="left">
        <el-form-item label="模型 ID" required>
          <el-input v-model="form.modelName" maxlength="128" placeholder="与平台模型 chatModel 一致" />
        </el-form-item>
        <el-form-item label="展示名" required>
          <el-input v-model="form.displayName" maxlength="64" placeholder="模型面板展示名称" />
        </el-form-item>
        <el-form-item label="供应商" required>
          <el-input v-model="form.provider" maxlength="32" placeholder="deepseek / bailian 等" />
        </el-form-item>
        <el-form-item label="能力标签">
          <el-input v-model="form.capabilityTags" maxlength="128" placeholder="reasoning,vision,tool,long-context" />
        </el-form-item>
        <el-form-item label="上下文长度">
          <el-input-number v-model="form.contextLength" :min="1" :max="2000000" :step="1000" />
        </el-form-item>
        <el-form-item label="输入单价">
          <el-input-number v-model="form.inputPricePer1k" :min="0" :step="100" />
          <span class="form-hint">微分 / 千 token</span>
        </el-form-item>
        <el-form-item label="输出单价">
          <el-input-number v-model="form.outputPricePer1k" :min="0" :step="100" />
          <span class="form-hint">微分 / 千 token</span>
        </el-form-item>
        <el-form-item label="倍率">
          <el-input-number v-model="form.multiplier" :min="0.01" :max="10" :step="0.1" :precision="2" />
          <span class="form-hint">1.00 表示不加价</span>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sortNo" :min="0" :step="1" />
        </el-form-item>
        <el-form-item label="限时免费">
          <el-switch v-model="form.free" />
          <span class="form-hint">开启后费用记 0</span>
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="form.active" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.catalog-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
}

.page-title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-xl);
  color: var(--color-text-primary);
}

.page-desc {
  margin: 0;
  max-width: 760px;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.catalog-card {
  border-radius: var(--radius-lg);
}

.form-hint {
  margin-left: var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
