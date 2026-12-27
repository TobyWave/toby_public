import { describe, expect, it } from 'vitest'
import type { Menu, MenuExportData, MenuImportItemResult } from '../../api/menu'
import {
  buildDirectoryTreeOptions,
  buildMenuExportFileName,
  countExportStats,
  detectExportScope,
  isBatchExportData,
  isValidMenuExportData,
  resolveCurrentDirectoryId,
  shouldAutoMergeDirectory,
  togglePreviewNodeSelection
} from './menuTransferUtils'

const sampleTree: Menu[] = [
  {
    id: '10',
    pageName: '入库管理',
    menuCode: 'inbound-dir',
    typeCode: 'MenuType_Menu',
    pageType: 'directory',
    children: [
      { id: '11', pageName: '入库单', menuCode: 'inbound-order', typeCode: 'MenuType_Menu', pageType: 'simple' },
      {
        id: '12',
        pageName: '入库报表',
        menuCode: 'inbound-report',
        typeCode: 'MenuType_Menu',
        pageType: 'directory',
        children: [
          { id: '13', pageName: '入库统计', menuCode: 'inbound-stat', typeCode: 'MenuType_Menu', pageType: 'simple' }
        ]
      }
    ]
  },
  {
    id: '20',
    pageName: '独立页面',
    menuCode: 'standalone',
    typeCode: 'MenuType_Menu',
    pageType: 'simple'
  }
]

describe('menuTransferUtils', () => {
  it('validates and classifies single, directory, and all export payloads', () => {
    const single: MenuExportData = {
      version: '1.0.0',
      exportTime: '2026-12-26T10:00:00',
      exportedBy: 'admin',
      menu: { pageName: '入库单', typeCode: 'MenuType_Menu', pageType: 'simple' }
    }
    expect(isValidMenuExportData(single)).toBe(true)
    expect(isBatchExportData(single)).toBe(false)
    expect(detectExportScope(single)).toBe('single')
    expect(countExportStats(single)).toEqual({ total: 1, directories: 0, pages: 1 })

    const dirPack: MenuExportData = {
      version: '2.0.0',
      scope: 'directory',
      exportTime: '2026-12-26T10:00:00',
      exportedBy: 'admin',
      menus: [
        {
          pageName: '入库管理',
          menuCode: 'inbound-dir',
          typeCode: 'MenuType_Menu',
          pageType: 'directory',
          children: [
            { pageName: '入库单', menuCode: 'inbound-order', typeCode: 'MenuType_Menu', pageType: 'simple' }
          ]
        }
      ]
    }
    expect(isValidMenuExportData(dirPack)).toBe(true)
    expect(isBatchExportData(dirPack)).toBe(true)
    expect(detectExportScope(dirPack)).toBe('directory')
    expect(countExportStats(dirPack)).toEqual({ total: 2, directories: 1, pages: 1 })
    expect(shouldAutoMergeDirectory(dirPack, { menuCode: 'INBOUND-DIR' })).toBe(true)
    expect(shouldAutoMergeDirectory(dirPack, { menuCode: 'other-dir' })).toBe(false)

    expect(isValidMenuExportData({ version: '2.0.0' })).toBe(false)
  })

  it('builds directory options and resolves current directory for pages and directories', () => {
    const dirs = buildDirectoryTreeOptions(sampleTree)
    expect(dirs).toHaveLength(1)
    expect(dirs[0].id).toBe('10')
    expect(dirs[0].children).toHaveLength(1)
    expect(dirs[0].children?.[0].id).toBe('12')

    expect(resolveCurrentDirectoryId(sampleTree, '10')).toBe('10')
    expect(resolveCurrentDirectoryId(sampleTree, '11')).toBe('10')
    expect(resolveCurrentDirectoryId(sampleTree, '13')).toBe('12')
    expect(resolveCurrentDirectoryId(sampleTree, '20')).toBeUndefined()
  })

  it('toggles preview node selection with descendants and required new ancestors', () => {
    const items: MenuImportItemResult[] = [
      { nodeKey: '0', parentNodeKey: null, depth: 0, pathLabel: '入库管理', pageName: '入库管理', pageType: 'directory', action: 'create' },
      { nodeKey: '0.0', parentNodeKey: '0', depth: 1, pathLabel: '入库管理 / 入库单', pageName: '入库单', pageType: 'simple', action: 'create' },
      { nodeKey: '0.1', parentNodeKey: '0', depth: 1, pathLabel: '入库管理 / 收货明细', pageName: '收货明细', pageType: 'simple', action: 'create' }
    ]

    let selected = new Set(['0', '0.0', '0.1'])
    selected = togglePreviewNodeSelection(items, selected, '0', false)
    expect(Array.from(selected)).toEqual([])

    selected = togglePreviewNodeSelection(items, selected, '0.0', true)
    expect(Array.from(selected).sort()).toEqual(['0', '0.0'])
  })

  it('builds safe export filenames for all scopes', () => {
    const now = new Date('2026-12-26T08:00:00.000Z')
    expect(buildMenuExportFileName('single', '入库/单', now)).toBe('入库_单_配置_2026-12-26T080000.json')
    expect(buildMenuExportFileName('directory', '入库管理', now)).toBe('入库管理_目录配置_2026-12-26T080000.json')
    expect(buildMenuExportFileName('all', undefined, now)).toBe('全部菜单_配置_2026-12-26T080000.json')
  })
})
