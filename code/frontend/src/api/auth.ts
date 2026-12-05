import { reactive } from 'vue'
import { clearCsrf, csrfHeaders, http, refreshCsrf } from './http'
import type { UserSession } from './types'

export const authState = reactive<{ user: UserSession | null; ready: boolean }>({ user: null, ready: false })

export async function restoreSession(): Promise<void> {
  try { authState.user = (await http.get<UserSession>('/auth/me')).data }
  catch { authState.user = null }
  finally { authState.ready = true }
}

export async function login(username: string, password: string): Promise<void> {
  await refreshCsrf()
  authState.user = (await http.post<UserSession>('/auth/login', { username, password },
    { headers: await csrfHeaders() })).data
  clearCsrf()
  await refreshCsrf()
  authState.ready = true
}

export async function logout(): Promise<void> {
  await http.post('/auth/logout', null, { headers: await csrfHeaders() })
  authState.user = null
  clearCsrf()
}
