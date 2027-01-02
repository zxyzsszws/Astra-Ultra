import {
  createRouter,
  createWebHistory,
  type RouteLocationNormalizedLoaded,
  type Router,
  type RouterHistory,
} from 'vue-router'
import type { Pinia } from 'pinia'
import { useWorkspace, tabFor, tabLimit } from '../stores/workspace'
import { useAuth } from '../stores/auth'
import type { components } from '../api/generated'
import LoginView from '../views/LoginView.vue'
import MessagesView from '../views/MessagesView.vue'
import SectionView from '../views/SectionView.vue'

type Role = components['schemas']['Role']
type Area = 'business' | 'manager' | 'admin' | 'account'

declare module 'vue-router' {
  interface RouteMeta {
    title?: string
    area?: Area
  }
}

function section(path: string, title: string, area: Area) {
  return { path, component: SectionView, meta: { title, area } }
}

function allowed(area: Area | undefined, role: Role) {
  if (area === 'manager') return role === 'MANAGER'
  if (area === 'admin') return role === 'ADMIN'
  if (area === 'business') return role !== 'ADMIN'
  return area === 'account'
}

export function loginDestination(
  router: Router,
  redirect: RouteLocationNormalizedLoaded['query'][string],
  role: Role,
) {
  if (typeof redirect === 'string' && /^\/[^/\\]/.test(redirect)) {
    const target = router.resolve(redirect)
    if (target.meta.area !== 'account' && allowed(target.meta.area, role)) return target.fullPath
  }
  return role === 'ADMIN' ? '/admin/users' : '/messages'
}

export function createAppRouter(pinia: Pinia, history: RouterHistory = createWebHistory()) {
  const auth = useAuth(pinia)
  const router = createRouter({
    history,
    routes: [
      { path: '/', redirect: '/login' },
      { path: '/login', name: 'login', component: LoginView, meta: { title: '登录' } },
      {
        path: '/work',
        component: () => import('../views/WorkbenchView.vue'),
        meta: { title: '工作台', area: 'business' },
      },
      {
        path: '/work/:itemType(event|question)/:itemId(\\d+)',
        component: () => import('../views/WorkbenchDetail.vue'),
        meta: { title: '工作台详情', area: 'business' },
      },
      { path: '/messages', component: MessagesView, meta: { area: 'business', title: '消息' } },
      {
        path: '/directory',
        component: () => import('../views/DirectoryView.vue'),
        meta: { title: '通讯录', area: 'business' },
      },
      { path: '/new', component: () => import('../views/NewPage.vue'), meta: { area: 'business', title: '新标签页' } },
      section('/review', '工作回顾', 'manager'),
      section('/dashboard', '数据看板', 'manager'),
      {
        path: '/admin',
        component: () => import('../views/AdminView.vue'),
        meta: { area: 'admin' },
        children: [
          { path: '', redirect: '/admin/users' },
          { path: 'users', component: () => import('../views/UsersView.vue'), meta: { title: '用户与权限' } },
          {
            path: 'skills',
            component: () => import('../views/SkillsView.vue'),
            meta: { title: 'Skill 管理' },
          },
          { path: 'model', component: () => import('../views/ModelView.vue'), meta: { title: '模型配置' } },
          { path: 'audit', component: () => import('../views/AuditView.vue'), meta: { title: '审计日志' } },
        ],
      },
      section('/403', '无权访问该页面', 'account'),
      { path: '/:pathMatch(.*)*', name: 'missing', component: SectionView, meta: { title: '页面不存在' } },
    ],
  })

  router.beforeEach(async (to) => {
    if (auth.token && !auth.user) {
      const reason = await auth.restore()
      if (auth.unavailable) return true // App 显示重试界面，保留当前地址。
      if (!auth.user) return { name: 'login', query: { reason: reason ?? 'expired' } }
    }
    if (to.name === 'missing') return true
    if (to.name === 'login') return auth.user ? auth.home : true
    if (!auth.user) return { name: 'login', query: { redirect: to.fullPath } }
    if (!allowed(to.meta.area, auth.user.role)) {
      return { path: '/403', query: { area: to.meta.area } }
    }
  })
  const workspace = useWorkspace(pinia)
  router.beforeResolve((to, from) => {
    if (!auth.user || auth.user.role === 'ADMIN') return
    const tab = tabFor(to.fullPath)
    if (!tab || workspace.tabs.some(t => t.key === tab.key)) return
    if (workspace.tabs.length >= tabLimit && workspace.active !== 'new') {
      workspace.notice = '已打开 10 个页面，请先关闭一个标签'
      return from.matched.length ? false : '/messages'
    }
  })
  router.afterEach((to, from, failure) => {
    if (!failure && auth.user && auth.user.role !== 'ADMIN' && tabFor(to.fullPath)) {
      workspace.visit(to.fullPath, !!from.matched.length)
    }
    if (!failure) document.title = (to.meta.title ?? '协同办公') + ' · Astra'
  })
  return router
}
