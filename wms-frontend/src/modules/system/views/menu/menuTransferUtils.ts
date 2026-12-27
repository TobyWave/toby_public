import type {
  Menu,
  MenuConfigExport,
  MenuExportData,
  MenuExportScope,
  MenuImportItemResult
} from '../../api/menu'

export const MAX_MENU_IMPORT_BYTES = 20 * 1024 * 1024

export interface MenuTreeStats {
  total: number
  directories: number
  pages: number
}

export interface DirectoryTreeOption {
  id: string
  pageName: string
  menuCode?: string
  children?: DirectoryTreeOption[]
}

export function isMenuDirectory(node: Pick<Menu, 'pageType' | 'children'> | Pick<MenuConfigExport, 'pageType' | 'children'> | null | undefined): boolean {
  if (!node) return false
  return node.pageType === 'directory' || Boolean(node.children && node.children.length > 0)
}

export function isBatchExportData(data: MenuExportData | null | undefined): boolean {
  if (!data) return false
  if (Array.isArray(data.menus) && data.menus.length > 0) return true
  return data.scope === 'directory' || data.scope === 'all'
}

export function isValidMenuExportData(data: unknown): data is MenuExportData {
  if (!data || typeof data !== 'object') return false
  const obj = data as Partial<MenuExportData>
  if (!obj.version) return false
  const hasSingle = Boolean(obj.menu && typeof obj.menu === 'object' && obj.menu.pageName)
  const hasBatch = Array.isArray(obj.menus) && obj.menus.length > 0
  return hasSingle || hasBatch
}

export function detectExportScope(data: MenuExportData | null | undefined): MenuExportScope {
  if (!data) return 'single'
  if (data.scope === 'all' || data.scope === 'directory' || data.scope === 'single') {
    return data.scope
  }
  if (Array.isArray(data.menus) && data.menus.length > 0) {
    return data.menus.length === 1 && isMenuDirectory(data.menus[0]) ? 'directory' : 'all'
  }
  return 'single'
}

export function countExportStats(data: MenuExportData | null | undefined): MenuTreeStats {
  if (!data) return { total: 0, directories: 0, pages: 0 }
  const roots = Array.isArray(data.menus) && data.menus.length > 0
    ? data.menus
    : data.menu ? [data.menu] : []
  return countMenuListStats(roots)
}

export function countMenuListStats(nodes: ReadonlyArray<Pick<MenuConfigExport, 'pageType' | 'children'>> | undefined): MenuTreeStats {
  const stats: MenuTreeStats = { total: 0, directories: 0, pages: 0 }
  if (!nodes?.length) return stats
  const visit = (list: ReadonlyArray<Pick<MenuConfigExport, 'pageType' | 'children'>>) => {
    for (const node of list) {
      stats.total += 1
      if (node.pageType === 'directory') {
        stats.directories += 1
      } else {
        stats.pages += 1
      }
      if (node.children?.length) {
        visit(node.children)
      }
    }
  }
  visit(nodes)
  return stats
}

export function findMenuNodeById(tree: Menu[], id: string | undefined | null): Menu | null {
  if (!id) return null
  for (const node of tree) {
    if (String(node.id) === String(id)) return node
    if (node.children?.length) {
      const found = findMenuNodeById(node.children, id)
      if (found) return found
    }
  }
  return null
}

/**
 * 查找指定菜单所属的目录节点ID：若自身是目录则返回自身ID，否则返回最近的父目录ID。
 */
export function resolveCurrentDirectoryId(tree: Menu[], menuId: string | undefined | null): string | undefined {
  if (!menuId) return undefined
  const walk = (nodes: Menu[], nearestDirId?: string): string | undefined => {
    for (const node of nodes) {
      const currentDirId = isMenuDirectory(node) ? String(node.id) : nearestDirId
      if (String(node.id) === String(menuId)) {
        return currentDirId
      }
      if (node.children?.length) {
        const found = walk(node.children, currentDirId)
        if (found) return found
      }
    }
    return undefined
  }
  return walk(tree, undefined)
}

export function buildDirectoryTreeOptions(tree: Menu[]): DirectoryTreeOption[] {
  const options: DirectoryTreeOption[] = []
  for (const node of tree) {
    if (!isMenuDirectory(node)) continue
    const children = node.children?.length ? buildDirectoryTreeOptions(node.children) : []
    options.push({
      id: String(node.id),
      pageName: node.pageName,
      menuCode: node.menuCode,
      children: children.length ? children : undefined
    })
  }
  return options
}

export function isSingleRootDirectoryPackage(data: MenuExportData | null | undefined): boolean {
  if (!data || !Array.isArray(data.menus) || data.menus.length !== 1) return false
  return isMenuDirectory(data.menus[0])
}

export function shouldAutoMergeDirectory(
  data: MenuExportData | null | undefined,
  targetDir: Pick<Menu, 'menuCode'> | null | undefined
): boolean {
  if (!targetDir?.menuCode || !isSingleRootDirectoryPackage(data)) return false
  const rootCode = data?.menus?.[0]?.menuCode?.trim().toLowerCase()
  return Boolean(rootCode && rootCode === targetDir.menuCode.trim().toLowerCase())
}

/**
 * 切换批量导入预览中的节点勾选状态：
 * - 勾选/取消目录时，联动其所有后代节点
 * - 勾选子节点时，若父节点是需要新建的目录，自动勾选祖先节点以避免落位错乱
 */
export function togglePreviewNodeSelection(
  items: MenuImportItemResult[],
  currentSelected: Set<string>,
  nodeKey: string,
  checked: boolean
): Set<string> {
  const next = new Set(currentSelected)
  const itemByKey = new Map(items.map(item => [item.nodeKey, item]))
  const prefix = nodeKey + '.'

  for (const item of items) {
    if (item.nodeKey === nodeKey || item.nodeKey.startsWith(prefix)) {
      if (checked) next.add(item.nodeKey)
      else next.delete(item.nodeKey)
    }
  }

  if (checked) {
    let cursor = itemByKey.get(nodeKey)?.parentNodeKey ?? null
    while (cursor) {
      const parent = itemByKey.get(cursor)
      if (!parent) break
      if (parent.action === 'create') {
        next.add(parent.nodeKey)
      }
      cursor = parent.parentNodeKey ?? null
    }
  }

  return next
}

export function buildMenuExportFileName(
  scope: MenuExportScope,
  label: string | undefined,
  now = new Date()
): string {
  const stamp = now.toISOString().slice(0, 19).replace(/:/g, '')
  const safeLabel = (label || '菜单').replace(/[\\/:*?"<>|]/g, '_')
  if (scope === 'all') {
    return `全部菜单_配置_${stamp}.json`
  }
  if (scope === 'directory') {
    return `${safeLabel}_目录配置_${stamp}.json`
  }
  return `${safeLabel}_配置_${stamp}.json`
}
