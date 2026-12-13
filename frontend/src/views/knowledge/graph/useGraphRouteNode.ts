import { watch } from 'vue'
import { useRoute } from 'vue-router'
import type { GraphNode } from '@/types/graph'

/**
 * 跨图谱跳转定位：读取路由 query.node，在图谱加载完成后选中同一实体。
 * 同一 query 只应用一次，避免筛选或数据刷新时反复覆盖用户的手动选择。
 */
export function useGraphRouteNode(
  nodes: () => GraphNode[],
  selectNode: (id: number) => void,
): void {
  const route = useRoute()
  let appliedNodeId = ''

  watch(
    [nodes, () => route.query.node],
    ([list, raw]) => {
      const value = Array.isArray(raw) ? raw[0] : raw
      const nodeId = Number(value ?? 0)
      if (!Number.isInteger(nodeId) || nodeId <= 0) {
        appliedNodeId = ''
        return
      }
      if (appliedNodeId === String(nodeId)) {
        return
      }
      if (!list.some((node) => node.id === nodeId)) {
        return
      }
      appliedNodeId = String(nodeId)
      selectNode(nodeId)
    },
    { immediate: true },
  )
}
