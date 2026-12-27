<template>
  <el-dialog
    v-model="visible"
    :title="sysText('菜单配置导入导出')"
    width="min(960px, 96vw)"
    top="5vh"
    append-to-body
    destroy-on-close
    :show-close="!busy"
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
  >
    <el-tabs v-model="activeTab">
      <!-- 导出标签页 -->
      <el-tab-pane :label="sysText('导出配置')" name="export">
        <div class="transfer-panel">
          <el-form label-width="110px">
            <el-form-item :label="sysText('导出范围')">
              <el-radio-group v-model="exportScope">
                <el-radio value="single" :disabled="!currentMenu">
                  {{ sysText('当前菜单') }}
                  <span v-if="currentMenu" class="muted-inline">（{{ currentMenu.pageName }}）</span>
                </el-radio>
                <el-radio value="directory" :disabled="!directoryOptions.length">
                  {{ sysText('当前目录及下属所有页面') }}
                </el-radio>
                <el-radio value="all" :disabled="!menuTree.length">
                  {{ sysText('所有菜单') }}
                </el-radio>
              </el-radio-group>
            </el-form-item>

            <el-form-item v-if="exportScope === 'directory'" :label="sysText('目标目录')">
              <el-tree-select
                v-model="exportDirectoryId"
                :data="directoryOptions"
                :props="{ label: 'pageName', value: 'id', children: 'children' }"
                check-strictly
                filterable
                default-expand-all
                :placeholder="sysText('请选择要导出的菜单目录')"
                style="width: 100%"
              />
            </el-form-item>

            <el-form-item v-if="exportScope === 'directory'" :label="sysText('目录节点')">
              <el-checkbox v-model="exportIncludeSelf">
                {{ sysText('包含该目录本身（推荐，便于完整还原目录结构）') }}
              </el-checkbox>
            </el-form-item>
          </el-form>

          <el-alert
            v-if="exportSummaryText"
            :title="exportSummaryText"
            type="info"
            :closable="false"
            show-icon
          />
        </div>
      </el-tab-pane>

      <!-- 导入标签页 -->
      <el-tab-pane :label="sysText('导入配置')" name="import">
        <div class="transfer-panel">
          <div class="import-toolbar">
            <el-button class="wms-btn wms-btn--business" :icon="Upload" :disabled="busy" @click="pickFile">
              {{ sysText('选择 JSON 配置文件') }}
            </el-button>
            <span v-if="importFileName" class="file-tag">{{ importFileName }}</span>
            <span v-else class="muted-inline">{{ sysText('支持单菜单、目录配置包及全量菜单配置文件（最大 20MB）') }}</span>
            <input
              ref="fileInputRef"
              type="file"
              accept="application/json,.json"
              style="display: none"
              @change="onFileSelected"
            />
          </div>

          <template v-if="parsedConfig">
            <el-alert
              :title="fileSummaryText"
              type="info"
              :closable="false"
              show-icon
              style="margin-bottom: 12px"
            />

            <el-form label-width="110px" size="small" class="import-options-form">
              <el-row :gutter="16">
                <el-col :span="14">
                  <el-form-item :label="sysText('导入策略')">
                    <el-radio-group v-model="importMode" :disabled="busy" @change="runPreview">
                      <el-radio value="sync">{{ sysText('智能同步（已有覆盖 + 缺失新建）') }}</el-radio>
                      <el-radio value="create_missing">{{ sysText('仅新增缺失（跳过已有）') }}</el-radio>
                      <el-radio value="create_all">{{ sysText('全部新建（冲突自动改编码）') }}</el-radio>
                    </el-radio-group>
                  </el-form-item>
                </el-col>
                <el-col :span="10">
                  <el-form-item :label="sysText('目标目录')">
                    <el-tree-select
                      v-model="importParentId"
                      :data="importTargetOptions"
                      :props="{ label: 'pageName', value: 'id', children: 'children' }"
                      check-strictly
                      filterable
                      default-expand-all
                      :disabled="busy"
                      style="width: 100%"
                      @change="handleTargetDirectoryChange"
                    />
                  </el-form-item>
                </el-col>
              </el-row>

              <el-row :gutter="16">
                <el-col v-if="canMergeIntoTarget" :span="14">
                  <el-form-item :label="sysText('目录合并')">
                    <el-checkbox v-model="mergeIntoTargetDirectory" :disabled="busy" @change="runPreview">
                      {{ sysText('直接将目录内下属页面导入到目标目录（不重复嵌套目录）') }}
                    </el-checkbox>
                  </el-form-item>
                </el-col>
                <el-col :span="canMergeIntoTarget ? 10 : 24">
                  <el-form-item :label="sysText('启用状态')">
                    <el-checkbox v-model="preserveStatus" :disabled="busy">
                      {{ sysText('新建菜单保留导出时的启用状态（不勾选则默认禁用）') }}
                    </el-checkbox>
                  </el-form-item>
                </el-col>
              </el-row>
            </el-form>

            <el-alert
              v-if="previewWarnings.length"
              type="warning"
              :title="sysText('导入提示')"
              :closable="false"
              show-icon
              style="margin-bottom: 10px"
            >
              <ul class="warning-list">
                <li v-for="(warning, idx) in previewWarnings" :key="idx">{{ warning }}</li>
              </ul>
            </el-alert>

            <div v-loading="previewLoading" class="preview-section">
              <div class="preview-summary">
                <el-space size="default">
                  <el-checkbox
                    :model-value="allPreviewSelected"
                    :indeterminate="previewIndeterminate"
                    :disabled="!previewItems.length || busy"
                    @change="toggleSelectAll"
                  >
                    {{ sysText('全选') }}（{{ selectedKeys.size }} / {{ previewItems.length }}）
                  </el-checkbox>
                  <el-checkbox v-model="showChangedOnly" :disabled="!previewItems.length">
                    {{ sysText('仅显示变更项') }}
                  </el-checkbox>
                </el-space>
                <el-space size="small">
                  <el-tag type="success" effect="light">{{ sysText('新增') }} {{ selectedActionStats.create }}</el-tag>
                  <el-tag type="warning" effect="light">{{ sysText('覆盖更新') }} {{ selectedActionStats.update }}</el-tag>
                  <el-tag type="info" effect="light">{{ sysText('跳过') }} {{ selectedActionStats.skip }}</el-tag>
                </el-space>
              </div>

              <el-alert
                v-if="previewItems.length && !hasActionableSelection"
                :title="sysText('当前勾选的菜单均无配置变化或已跳过，无需执行导入')"
                type="info"
                :closable="false"
                show-icon
                style="margin-bottom: 8px"
              />

              <el-table
                :data="displayedPreviewItems"
                row-key="nodeKey"
                border
                size="small"
                max-height="340"
              >
                <el-table-column width="42" align="center">
                  <template #default="{ row }">
                    <el-checkbox
                      :model-value="selectedKeys.has(row.nodeKey)"
                      :disabled="busy"
                      @change="(val: any) => toggleNode(row.nodeKey, val === true)"
                    />
                  </template>
                </el-table-column>
                <el-table-column :label="sysText('菜单名称')" min-width="210" show-overflow-tooltip>
                  <template #default="{ row }">
                    <span class="tree-name-cell" :style="{ paddingLeft: `${row.depth * 18}px` }">
                      <el-icon class="node-kind-icon">
                        <Folder v-if="row.pageType === 'directory'" />
                        <Document v-else />
                      </el-icon>
                      <span>{{ row.pageName }}</span>
                    </span>
                  </template>
                </el-table-column>
                <el-table-column :label="sysText('菜单编码')" min-width="150" show-overflow-tooltip>
                  <template #default="{ row }">
                    <template v-if="row.menuCode && row.resolvedMenuCode && row.menuCode !== row.resolvedMenuCode">
                      <span class="code-old">{{ row.menuCode }}</span>
                      <span> → </span>
                      <span class="code-new">{{ row.resolvedMenuCode }}</span>
                    </template>
                    <span v-else>{{ row.resolvedMenuCode || row.menuCode || '-' }}</span>
                  </template>
                </el-table-column>
                <el-table-column :label="sysText('预计动作')" width="100" align="center">
                  <template #default="{ row }">
                    <el-tag v-if="!selectedKeys.has(row.nodeKey)" type="info" size="small">{{ sysText('不导入') }}</el-tag>
                    <el-tag v-else-if="row.action === 'create'" type="success" size="small">{{ sysText('新增') }}</el-tag>
                    <el-tag v-else-if="row.action === 'update'" type="warning" size="small">{{ sysText('覆盖更新') }}</el-tag>
                    <el-tag v-else type="info" size="small">{{ sysText('跳过') }}</el-tag>
                  </template>
                </el-table-column>
                <el-table-column :label="sysText('匹配目标 / 说明')" min-width="190" show-overflow-tooltip>
                  <template #default="{ row }">
                    <span v-if="row.reason">{{ row.reason }}</span>
                    <span v-else-if="row.targetPageName">{{ sysText('匹配') }}：{{ row.targetPageName }}</span>
                    <span v-else class="muted-inline">-</span>
                  </template>
                </el-table-column>
                <el-table-column :label="sysText('差异')" width="84" align="center">
                  <template #default="{ row }">
                    <el-button
                      v-if="row.action === 'update' && row.diffs && Object.keys(row.diffs).length"
                      link
                      type="primary"
                      size="small"
                      @click="openDiffDetail(row)"
                    >
                      {{ Object.keys(row.diffs).length }} {{ sysText('项') }}
                    </el-button>
                    <span v-else class="muted-inline">-</span>
                  </template>
                </el-table-column>
              </el-table>
            </div>
          </template>
        </div>
      </el-tab-pane>
    </el-tabs>

    <template #footer>
      <el-space>
        <el-button class="wms-btn wms-btn--outline" :disabled="busy" @click="visible = false">
          {{ sysText('取消') }}
        </el-button>
        <el-button
          v-if="activeTab === 'export'"
          class="wms-btn wms-btn--solid"
          :icon="Download"
          :loading="exporting"
          :disabled="busy || !canExport"
          @click="executeExport"
        >
          {{ sysText('导出 JSON') }}
        </el-button>
        <el-button
          v-else
          class="wms-btn wms-btn--solid"
          :icon="Check"
          :loading="importing"
          :disabled="busy || !canConfirmImport"
          @click="confirmImport"
        >
          {{ sysText('确认导入') }}
        </el-button>
      </el-space>
    </template>

    <!-- 节点差异详情弹窗 -->
    <el-dialog
      v-model="diffDetailVisible"
      :title="`${sysText('配置差异')} - ${diffDetailTitle}`"
      width="680px"
      append-to-body
    >
      <el-table :data="diffDetailList" border size="small" max-height="380">
        <el-table-column :label="sysText('字段')" prop="field" width="120" />
        <el-table-column :label="sysText('当前值')" prop="oldValue" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">{{ row.oldValue || '-' }}</template>
        </el-table-column>
        <el-table-column :label="sysText('新值')" prop="newValue" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">{{ row.newValue || '-' }}</template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Check, Document, Download, Folder, Upload } from '@element-plus/icons-vue'
import { sysText } from '@/locales/systemText'
import { showFailure } from '@/utils/requestError'
import {
  menuApi,
  type ConfigDiff,
  type Menu,
  type MenuExportData,
  type MenuExportScope,
  type MenuImportItemResult,
  type MenuImportResponse
} from '../../api/menu'
import {
  MAX_MENU_IMPORT_BYTES,
  buildDirectoryTreeOptions,
  buildMenuExportFileName,
  countExportStats,
  countMenuListStats,
  detectExportScope,
  findMenuNodeById,
  isSingleRootDirectoryPackage,
  isValidMenuExportData,
  resolveCurrentDirectoryId,
  shouldAutoMergeDirectory,
  togglePreviewNodeSelection,
  type DirectoryTreeOption
} from './menuTransferUtils'

export interface OpenExportPreset {
  scope?: MenuExportScope
  menuId?: string
  includeSelf?: boolean
}

export interface OpenImportPreset {
  parentId?: string
  fileName?: string
  config?: MenuExportData
}

const props = defineProps<{
  menuTree: Menu[]
  selectedMenu: Menu | null
}>()

const emit = defineEmits<{
  imported: [response: MenuImportResponse]
}>()

const ROOT_TARGET_ID = '0'

const visible = ref(false)
const activeTab = ref<'export' | 'import'>('export')

// 导出状态
const exportScope = ref<MenuExportScope>('all')
const exportMenuId = ref<string | undefined>(undefined)
const exportDirectoryId = ref<string | undefined>(undefined)
const exportIncludeSelf = ref(true)
const exporting = ref(false)

// 导入状态
const fileInputRef = ref<HTMLInputElement>()
const importFileName = ref('')
const parsedConfig = ref<MenuExportData | null>(null)
const importMode = ref<'sync' | 'create_missing' | 'create_all'>('sync')
const importParentId = ref<string>(ROOT_TARGET_ID)
const mergeIntoTargetDirectory = ref(false)
const preserveStatus = ref(false)
const previewLoading = ref(false)
const importing = ref(false)
const previewItems = ref<MenuImportItemResult[]>([])
const previewWarnings = ref<string[]>([])
const selectedKeys = ref<Set<string>>(new Set())
const showChangedOnly = ref(false)

// 差异详情
const diffDetailVisible = ref(false)
const diffDetailTitle = ref('')
const diffDetailList = ref<ConfigDiff[]>([])

const busy = computed(() => exporting.value || importing.value || previewLoading.value)

const currentMenu = computed(() => {
  if (exportMenuId.value) {
    return findMenuNodeById(props.menuTree, exportMenuId.value) || props.selectedMenu
  }
  return props.selectedMenu
})

const directoryOptions = computed<DirectoryTreeOption[]>(() => buildDirectoryTreeOptions(props.menuTree))

const importTargetOptions = computed<DirectoryTreeOption[]>(() => [
  { id: ROOT_TARGET_ID, pageName: sysText('根目录（顶级菜单）') },
  ...directoryOptions.value
])

const selectedExportDirectory = computed(() => findMenuNodeById(props.menuTree, exportDirectoryId.value))

const exportSummaryText = computed(() => {
  if (exportScope.value === 'single') {
    if (!currentMenu.value) return ''
    return sysText('将导出单个菜单「{0}」的完整配置。', currentMenu.value.pageName)
  }
  if (exportScope.value === 'directory') {
    const dir = selectedExportDirectory.value
    if (!dir) return sysText('请选择一个菜单目录')
    const nodes = exportIncludeSelf.value ? [dir] : (dir.children || [])
    const stats = countMenuListStats(nodes)
    if (!stats.total) {
      return sysText('目录「{0}」下暂无子页面可导出。', dir.pageName)
    }
    return sysText('将导出目录「{0}」：共 {1} 项（{2} 个目录、{3} 个页面）。', dir.pageName, stats.total, stats.directories, stats.pages)
  }
  const allStats = countMenuListStats(props.menuTree)
  return sysText('将导出系统中全部可见菜单：共 {0} 项（{1} 个目录、{2} 个页面）。', allStats.total, allStats.directories, allStats.pages)
})

const canExport = computed(() => {
  if (exportScope.value === 'single') return Boolean(currentMenu.value?.id)
  if (exportScope.value === 'directory') {
    const dir = selectedExportDirectory.value
    if (!dir) return false
    return exportIncludeSelf.value || Boolean(dir.children?.length)
  }
  return props.menuTree.length > 0
})

const fileSummaryText = computed(() => {
  if (!parsedConfig.value) return ''
  const scope = detectExportScope(parsedConfig.value)
  const scopeLabel = scope === 'all'
    ? sysText('全部菜单配置')
    : scope === 'directory'
      ? sysText('目录及下属页面配置')
      : sysText('单个菜单配置')
  const stats = countExportStats(parsedConfig.value)
  const by = parsedConfig.value.exportedBy ? ` · ${sysText('导出人')}: ${parsedConfig.value.exportedBy}` : ''
  return `${scopeLabel}：${sysText('共 {0} 项（{1} 个目录、{2} 个页面）', stats.total, stats.directories, stats.pages)}${by}`
})

const canMergeIntoTarget = computed(() => {
  return importParentId.value !== ROOT_TARGET_ID && isSingleRootDirectoryPackage(parsedConfig.value)
})

const allPreviewSelected = computed(() =>
  previewItems.value.length > 0 && selectedKeys.value.size === previewItems.value.length
)

const previewIndeterminate = computed(() =>
  selectedKeys.value.size > 0 && selectedKeys.value.size < previewItems.value.length
)

const selectedActionStats = computed(() => {
  let create = 0
  let update = 0
  let skip = 0
  for (const item of previewItems.value) {
    if (!selectedKeys.value.has(item.nodeKey)) {
      skip += 1
    } else if (item.action === 'create') {
      create += 1
    } else if (item.action === 'update') {
      update += 1
    } else {
      skip += 1
    }
  }
  return { create, update, skip }
})

const displayedPreviewItems = computed(() =>
  showChangedOnly.value
    ? previewItems.value.filter(item => item.action !== 'skip')
    : previewItems.value
)

const hasActionableSelection = computed(() =>
  selectedActionStats.value.create + selectedActionStats.value.update > 0
)

const canConfirmImport = computed(() =>
  Boolean(parsedConfig.value && previewItems.value.length > 0 && hasActionableSelection.value)
)

function resetImportState() {
  importFileName.value = ''
  parsedConfig.value = null
  previewItems.value = []
  previewWarnings.value = []
  selectedKeys.value = new Set()
  showChangedOnly.value = false
  preserveStatus.value = false
  mergeIntoTargetDirectory.value = false
}

function openExport(preset?: OpenExportPreset) {
  resetImportState()
  activeTab.value = 'export'
  exportMenuId.value = preset?.menuId ?? props.selectedMenu?.id
  const resolvedDirId = resolveCurrentDirectoryId(props.menuTree, exportMenuId.value)
    ?? directoryOptions.value[0]?.id
  exportDirectoryId.value = resolvedDirId
  exportIncludeSelf.value = preset?.includeSelf ?? true

  if (preset?.scope) {
    exportScope.value = preset.scope
  } else if (resolvedDirId) {
    exportScope.value = 'directory'
  } else if (exportMenuId.value) {
    exportScope.value = 'single'
  } else {
    exportScope.value = 'all'
  }

  visible.value = true
}

async function openImport(preset?: OpenImportPreset) {
  resetImportState()
  activeTab.value = 'import'
  importMode.value = 'sync'
  importParentId.value = preset?.parentId || ROOT_TARGET_ID
  visible.value = true

  if (preset?.config) {
    importFileName.value = preset.fileName || 'menu-config.json'
    await loadParsedConfig(preset.config, Boolean(preset.parentId))
  }
}

async function executeExport() {
  if (!canExport.value || busy.value) return
  exporting.value = true
  try {
    const scope = exportScope.value
    const targetId = scope === 'single'
      ? currentMenu.value?.id
      : scope === 'directory'
        ? exportDirectoryId.value
        : undefined
    const label = scope === 'single'
      ? currentMenu.value?.pageName
      : scope === 'directory'
        ? selectedExportDirectory.value?.pageName
        : undefined

    const data = await menuApi.exportMenuConfig({
      scope,
      menuId: targetId,
      includeSelf: scope === 'directory' ? exportIncludeSelf.value : undefined
    })

    const jsonStr = JSON.stringify(data, null, 2)
    const blob = new Blob([jsonStr], { type: 'application/json' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = buildMenuExportFileName(scope, label)
    link.click()
    URL.revokeObjectURL(url)

    ElMessage.success(sysText('配置导出成功'))
    visible.value = false
  } catch (error: any) {
    showFailure(error, sysText('导出失败'))
  } finally {
    exporting.value = false
  }
}

function pickFile() {
  fileInputRef.value?.click()
}

async function onFileSelected(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return

  if (!file.name.toLowerCase().endsWith('.json')) {
    ElMessage.error(sysText('请选择JSON文件'))
    return
  }
  if (file.size > MAX_MENU_IMPORT_BYTES) {
    ElMessage.error(sysText('文件大小不能超过20MB'))
    return
  }

  try {
    const parsed = JSON.parse(await file.text())
    if (!isValidMenuExportData(parsed)) {
      ElMessage.error(sysText('无效的配置文件格式'))
      return
    }
    importFileName.value = file.name
    await loadParsedConfig(parsed, importParentId.value !== ROOT_TARGET_ID)
  } catch (error: any) {
    ElMessage.error(sysText('解析文件失败: ') + (error?.message || error))
  }
}

async function loadParsedConfig(config: MenuExportData, keepParentSelection: boolean) {
  parsedConfig.value = config
  const scope = detectExportScope(config)
  if (scope === 'all') {
    importParentId.value = ROOT_TARGET_ID
  } else if (!keepParentSelection) {
    const currentDirId = resolveCurrentDirectoryId(props.menuTree, props.selectedMenu?.id)
    importParentId.value = currentDirId || ROOT_TARGET_ID
  }
  syncAutoMergeOption()
  await runPreview()
}

function syncAutoMergeOption() {
  if (!canMergeIntoTarget.value) {
    mergeIntoTargetDirectory.value = false
    return
  }
  const targetDir = findMenuNodeById(props.menuTree, importParentId.value)
  mergeIntoTargetDirectory.value = shouldAutoMergeDirectory(parsedConfig.value, targetDir)
}

async function handleTargetDirectoryChange() {
  syncAutoMergeOption()
  await runPreview()
}

async function runPreview() {
  if (!parsedConfig.value) return
  previewLoading.value = true
  try {
    const res = await menuApi.importMenuConfig({
      previewOnly: true,
      mode: importMode.value,
      parentId: importParentId.value === ROOT_TARGET_ID ? undefined : importParentId.value,
      mergeIntoTargetDirectory: canMergeIntoTarget.value ? mergeIntoTargetDirectory.value : undefined,
      preserveStatus: preserveStatus.value,
      config: parsedConfig.value
    })
    previewItems.value = res.items || []
    previewWarnings.value = res.warnings || []
    selectedKeys.value = new Set(previewItems.value.map(item => item.nodeKey))
  } catch (error: any) {
    previewItems.value = []
    previewWarnings.value = []
    selectedKeys.value = new Set()
    showFailure(error, sysText('导入预览失败'))
  } finally {
    previewLoading.value = false
  }
}

function toggleSelectAll(val: unknown) {
  selectedKeys.value = val === true
    ? new Set(previewItems.value.map(item => item.nodeKey))
    : new Set()
}

function toggleNode(nodeKey: string, checked: boolean) {
  selectedKeys.value = togglePreviewNodeSelection(previewItems.value, selectedKeys.value, nodeKey, checked)
}

function openDiffDetail(row: MenuImportItemResult) {
  diffDetailTitle.value = row.pathLabel || row.pageName
  diffDetailList.value = row.diffs ? Object.values(row.diffs) : []
  diffDetailVisible.value = true
}

async function confirmImport() {
  if (!parsedConfig.value || !canConfirmImport.value || busy.value) return

  const { create, update, skip } = selectedActionStats.value
  const confirmMsg = update > 0
    ? sysText('确认导入？预计新增 {0} 项、覆盖更新 {1} 项（覆盖前将自动归档）、跳过 {2} 项。', create, update, skip)
    : sysText('确认导入？预计新增 {0} 项、跳过 {1} 项。', create, skip)

  try {
    await ElMessageBox.confirm(confirmMsg, sysText('确认导入菜单配置'), {
      type: update > 0 ? 'warning' : 'info',
      confirmButtonText: sysText('确认导入'),
      cancelButtonText: sysText('取消')
    })
  } catch {
    return
  }

  importing.value = true
  try {
    const res = await menuApi.importMenuConfig({
      previewOnly: false,
      mode: importMode.value,
      parentId: importParentId.value === ROOT_TARGET_ID ? undefined : importParentId.value,
      mergeIntoTargetDirectory: canMergeIntoTarget.value ? mergeIntoTargetDirectory.value : undefined,
      preserveStatus: preserveStatus.value,
      selectedNodeKeys: Array.from(selectedKeys.value),
      config: parsedConfig.value
    })

    ElMessage.success(
      sysText('导入完成：新增 {0} 项，更新 {1} 项，跳过 {2} 项', res.createdCount ?? 0, res.updatedCount ?? 0, res.skippedCount ?? 0)
    )
    visible.value = false
    emit('imported', res)
  } catch (error: any) {
    showFailure(error, sysText('导入失败'))
  } finally {
    importing.value = false
  }
}

defineExpose({
  openExport,
  openImport
})
</script>

<style scoped>
.transfer-panel {
  min-height: 180px;
}

.import-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.file-tag {
  font-size: 13px;
  color: var(--el-text-color-primary);
  font-weight: 500;
}

.muted-inline {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.import-options-form {
  margin-bottom: 8px;
}

.warning-list {
  margin: 4px 0 0;
  padding-left: 1.2em;
  font-size: 12px;
}

.preview-section {
  margin-top: 8px;
}

.preview-summary {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}

.tree-name-cell {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.node-kind-icon {
  color: var(--el-text-color-secondary);
}

.code-old {
  color: var(--el-text-color-secondary);
  text-decoration: line-through;
}

.code-new {
  color: var(--el-color-warning);
  font-weight: 500;
}
</style>
