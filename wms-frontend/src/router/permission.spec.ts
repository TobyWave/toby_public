import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp } from 'vue'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'

const storage = vi.hoisted(() => {
  const memory = new Map<string, string>()
  const localStorage = {
    getItem: (key: string) => memory.get(key) ?? null,
    setItem: (key: string, value: string) => {
      memory.set(key, String(value))
    },
    removeItem: (key: string) => {
      memory.delete(key)
    },
    clear: () => {
      memory.clear()
    }
  }
  Object.defineProperty(globalThis, 'localStorage', { value: localStorage, configurable: true })
  return memory
})

const requestMock = vi.hoisted(() => vi.fn())

vi.mock('@/utils/request', () => {
  const request = (config: { url?: string }) => requestMock(config)
  request.get = (url: string) => requestMock({ url, method: 'get' })
  request.post = (url: string) => requestMock({ url, method: 'post' })
  return { default: request }
})

vi.mock('./index', () => ({
  default: {
    beforeEach: () => undefined,
    afterEach: () => undefined
  }
}))

vi.mock('nprogress', () => ({
  default: {
    configure: () => undefined,
    start: () => undefined,
    done: () => undefined
  }
}))

vi.mock('nprogress/nprogress.css', () => ({}))

vi.mock('element-plus', () => ({
  ElMessage: { error: () => undefined }
}))

import { registerPermissionGuard, resetSessionRoleRefreshForTests } from './permission'
import { useUserStore } from '@/store/modules/user'
import { loadTabSnapshots, saveTabSnapshots } from '@/components/tabState'

const Dummy = { render: () => null }

function buildRouter() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/login', component: Dummy },
      { path: '/dashboard', component: Dummy, meta: { requiresAuth: true } },
      { path: '/page/:code', name: 'MenuPage', component: Dummy, meta: { requiresAuth: true } },
      { path: '/dynamic/:menuId', name: 'DynamicRoute', component: Dummy, meta: { requiresAuth: true } },
      { path: '/', component: Dummy, meta: { requiresAuth: true } },
      { path: '/system/user', component: Dummy, meta: { requiresAuth: true } },
      { path: '/system/menu', component: Dummy, meta: { requiresAuth: true } },
      { path: '/403', component: Dummy, meta: { requiresAuth: true } }
    ]
  })
  registerPermissionGuard(router)
  createApp(Dummy).use(router)
  return router
}

describe('permission role refresh', () => {
  beforeEach(() => {
    storage.clear()
    setActivePinia(createPinia())
    resetSessionRoleRefreshForTests()
    requestMock.mockReset()
    requestMock.mockResolvedValue([])
  })

  it.each([
    ['reload', '/page/example?filter=A', '/dashboard'],
    ['reload', '/dashboard', '/dashboard'],
    ['navigate', '/page/example?filter=A', '/page/example?filter=A']
  ])('导航类型 %s 从 %s 进入 %s，后续菜单可正常打开', async (type, initial, expected) => {
    const session = new Map<string, string>()
    vi.stubGlobal('sessionStorage', { getItem: session.get.bind(session), setItem: session.set.bind(session) })
    vi.stubGlobal('performance', { getEntriesByType: () => [{ type }] })
    try {
      const store = useUserStore()
      store.token = 'tok-menu'
      requestMock.mockResolvedValue({ username: 'alice', roleCodes: ['USER'] })
      store.menusList = [{ id: '42', pageName: '示例', typeCode: 'MenuType_Menu', tableName: 'example' }]
      const tabs = [{ name: '42', pinned: true, closable: false }, { name: 'profile', closable: true }]
      saveTabSnapshots('alice', tabs)
      saveTabSnapshots('bob', tabs)
      const router = buildRouter()
      await router.push(initial)
      expect(router.currentRoute.value.fullPath).toBe(expected)
      expect(loadTabSnapshots('alice')).toHaveLength(type === 'reload' ? 0 : 2)
      expect(loadTabSnapshots('bob')).toHaveLength(2)
      await router.push('/page/example')
      expect(router.currentRoute.value.path).toBe('/page/example')
    } finally {
      vi.unstubAllGlobals()
    }
  })
})
