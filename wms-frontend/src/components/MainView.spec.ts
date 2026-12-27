import { createSSRApp, defineComponent, h, reactive } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { afterEach, expect, it, vi } from 'vitest'
import MainView from './MainView.vue'

const mockDashboard = defineComponent({
  setup: () => () => h('section', 'dashboard-home'),
})

const mockState = reactive<{
  route: {
    path: string
    name?: string
    matched?: Array<{ components?: { default?: any } }>
    meta?: Record<string, any>
  }
  username: string
  menusList: any[]
}>({
  route: { path: '/dashboard', name: 'MenuPage' },
  username: 'admin',
  menusList: [],
})

vi.mock('vue-router', () => ({
  useRouter: () => ({}),
  useRoute: () => mockState.route,
}))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({
    get username() {
      return mockState.username
    },
    get menusList() {
      return mockState.menusList
    },
  }),
}))
vi.mock('@/store/modules/locale', () => ({ useLocaleStore: () => ({ locale: 'zh-CN' }) }))
vi.mock('./TabActions.vue', () => ({ default: () => null }))
vi.mock('@/views/dashboard/DashboardView.vue', () => ({ __esModule: true, default: () => h('section', 'dashboard-home') }))
vi.mock('@/modules/system/views/menu/MenuManagement.vue', () => ({
  __esModule: true,
  default: {
    props: ['menuId'],
    setup: (props: { menuId: string }) => () => h('section', 'menu-management-' + props.menuId),
  },
}))
vi.mock('@/modules/system/views/menu/ExportButtonDialog.vue', () => ({
  __esModule: true,
  default: () => h('section', 'export-button-dialog'),
}))
vi.mock('@/modules/system/views/dict/DictManagement.vue', () => ({
  __esModule: true,
  default: () => h('section', 'dict-management'),
}))
vi.mock('@/modules/system/views/config/SystemConfigManagement.vue', () => ({
  __esModule: true,
  default: () => h('section', 'config-management'),
}))
vi.mock('@/views/system/HomePageConfig.vue', () => ({
  __esModule: true,
  default: () => h('section', 'homepage-config'),
}))
function createStubApp() {
  const app = createSSRApp(MainView)
  const wrapper = defineComponent({
    props: ['name'],
    setup: (props, { slots }) => () => h('div', { 'data-pane': props.name }, slots.default?.()),
  })
  for (const name of ['ElTabs', 'ElTabPane', 'ElIcon', 'Refresh', 'ArrowDown', 'FullScreen', 'HomeFilled', 'Paperclip', 'Reading']) {
    app.component(name, wrapper)
  }
  return app
}

function memoryStorage(initial: Record<string, string> = {}) {
  const store = new Map<string, string>(Object.entries(initial))
  return {
    getItem: (key: string) => store.get(key) ?? null,
    setItem: (key: string, value: string) => { store.set(key, value) },
    removeItem: (key: string) => { store.delete(key) },
  }
}

afterEach(() => {
  vi.unstubAllGlobals()
})

it('在首页恢复已保存的系统管理页签时，菜单管理等固定页签挂载各自组件而不复用首页', async () => {
  mockState.route = {
    path: '/dashboard',
    name: 'Dashboard',
    matched: [{}, { components: { default: mockDashboard } }],
  }
  mockState.menusList = [
    { id: '44', pageName: '菜单管理', linkType: 'internal', menuCode: 'menu', url: '/system/menu' },
    { id: '45', pageName: '数据字典', linkType: 'internal', menuCode: 'dict', url: '/system/dict' },
    { id: '46', pageName: '系统配置', linkType: 'internal', menuCode: 'config', url: '/system/config' },
    { id: '47', pageName: '首页配置', linkType: 'internal', menuCode: 'homepage-config', url: '/system/homepage-config' },
  ]
  vi.stubGlobal('sessionStorage', memoryStorage({
    'wms:tabs:v1:admin': JSON.stringify([
      { name: '44', pinned: false },
      { name: '45', pinned: false },
      { name: '46', pinned: false },
      { name: '47', pinned: false },
    ]),
  }))

  const html = await renderToString(createStubApp())
  expect(html).toContain('data-pane="44"')
  expect(html).toContain('menu-management-44')
  expect(html).toContain('dict-management')
  expect(html).toContain('config-management')
  expect(html).toContain('homepage-config')
  expect(html).not.toContain('export-button-dialog')
  // 首页只应在 Home 页签中出现一次，不应被复制到恢复的系统页签中
  expect(html.match(/dashboard-home/g)?.length).toBe(1)
})
