import { beginSession, endSession, readToken, saveToken } from './sessionState'
import { useWorkspace } from './workspace'
import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api, ApiError } from '../api/client'
import type { components } from '../api/generated'

type Schemas = components['schemas']
export const sessionKey = 'astra.session.token'
export const roleNames = {
  FRONTLINE: '一线员工',
  OPS: '运维人员',
  MANAGER: '业务管理人员',
  ADMIN: '系统管理员',
} satisfies Record<Schemas['Role'], string>

export const useAuth = defineStore('auth', () => {
  const token = ref(readToken(sessionKey))
  const workspace = useWorkspace()
  function identify(profile: Schemas['UserProfile'], fresh = false) {
    beginSession(profile.id, profile.role, fresh)
    workspace.restore(profile.role)
    user.value = profile
  }
  const user = ref<Schemas['UserProfile']>()
  const restoring = ref(false)
  const unavailable = ref(false)
  const home = computed(() => (user.value?.role === 'ADMIN' ? '/admin/users' : '/messages'))
  let pending: Promise<'disabled' | undefined> | undefined

  function clear() {
    saveToken(sessionKey, '')
    endSession()
    workspace.restore('ADMIN')
    user.value = undefined
    token.value = ''
    unavailable.value = false
  }

  async function signIn(credentials: Schemas['LoginRequest']) {
    const result = await api.login(credentials)
    if (result.user.status !== 'ACTIVE') return false
    saveToken(sessionKey, result.token)
    token.value = result.token
    identify(result.user, true)
    return true
  }

  function restore() {
    if (!token.value || user.value) return
    if (pending) return pending
    const current = token.value
    restoring.value = true
    unavailable.value = false
    pending = api
      .me(current)
      .then((profile) => {
        if (current !== token.value) return
        if (profile.status !== 'ACTIVE') {
          clear()
          return 'disabled' as const
        }
        identify(profile)
      })
      .catch((error): 'disabled' | undefined => {
        if (current !== token.value) return
        if (error instanceof ApiError && [401, 403].includes(error.status)) {
          clear()
          if (error.status === 401 && error.code === 'AUTH_ACCOUNT_DISABLED') return 'disabled'
        } else unavailable.value = true
      })
      .finally(() => {
        restoring.value = false
        pending = undefined
      })
    return pending
  }

  function signOut() {
    const current = token.value
    clear()
    // 即使服务不可达，退出也不能让当前标签继续展示上一个账号的内容。
    if (current) void api.logout(current).catch(() => undefined)
  }

  return { user, token, restoring, unavailable, home, signIn, restore, clear, signOut }
})
