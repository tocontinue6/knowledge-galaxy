import type { Folder } from '@/types/file'

/** 根目录固定 id，与后端约定 parentId=0 表示项目根目录 */
export const ROOT_FOLDER_ID = 0

/** 根目录展示名称 */
export const ROOT_FOLDER_NAME = '根目录'

/** 文件夹树节点，children 由扁平列表组装而来 */
export type FolderTreeNode = {
  id: number
  name: string
  parentId: number
  sortOrder: number
  children: FolderTreeNode[]
}

/** 组装树节点，保留后端返回的排序字段 */
function toTreeNode(folder: Folder): FolderTreeNode {
  return {
    id: folder.id,
    name: folder.name,
    parentId: folder.parentId,
    sortOrder: folder.sortOrder,
    children: [],
  }
}

/** 按 sortOrder、id 递归排序，保证同级目录顺序稳定 */
function sortNodes(nodes: FolderTreeNode[]): FolderTreeNode[] {
  nodes.sort((left, right) => left.sortOrder - right.sortOrder || left.id - right.id)
  nodes.forEach((node) => sortNodes(node.children))
  return nodes
}

/**
 * 把扁平文件夹列表组装成树。
 * 父节点缺失时挂到根下，避免数据异常导致节点在树中丢失。
 */
export function buildFolderTree(folders: Folder[]): FolderTreeNode[] {
  const nodeMap = new Map<number, FolderTreeNode>()
  folders.forEach((folder) => {
    nodeMap.set(folder.id, toTreeNode(folder))
  })

  const roots: FolderTreeNode[] = []
  nodeMap.forEach((node) => {
    const parent = node.parentId === ROOT_FOLDER_ID ? null : nodeMap.get(node.parentId)
    if (parent) {
      parent.children.push(node)
    } else {
      roots.push(node)
    }
  })
  return sortNodes(roots)
}

/** 组装带根节点的树，id=0 的根节点对应项目根目录，供树组件直接渲染 */
export function buildFolderTreeWithRoot(
  folders: Folder[],
  rootName: string = ROOT_FOLDER_NAME,
): FolderTreeNode[] {
  return [
    {
      id: ROOT_FOLDER_ID,
      name: rootName,
      parentId: -1,
      sortOrder: 0,
      children: buildFolderTree(folders),
    },
  ]
}

/** 收集自身与全部子孙目录 id，用于禁止把目录移动到自身子树下 */
export function collectFolderIds(folders: Folder[], folderId: number): number[] {
  const childrenMap = new Map<number, number[]>()
  folders.forEach((folder) => {
    const children = childrenMap.get(folder.parentId) ?? []
    children.push(folder.id)
    childrenMap.set(folder.parentId, children)
  })

  const result: number[] = []
  const walk = (id: number): void => {
    result.push(id)
    ;(childrenMap.get(id) ?? []).forEach(walk)
  }
  walk(folderId)
  return result
}
