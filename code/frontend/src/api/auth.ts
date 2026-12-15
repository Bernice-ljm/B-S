import { reactive } from 'vue'
import { clearCsrf, csrfHeaders, http, refreshCsrf } from './http'
import type { DepartmentSummary, UserSession } from './types'

export const authState = reactive<{ user: UserSession | null; ready: boolean }>({ user: null, ready: false })

http.interceptors.response.use(response => response, error => {
  if (error?.response?.status === 401) { authState.user = null; clearCsrf() }
  return Promise.reject(error)
})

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

export async function registrationOptions(): Promise<DepartmentSummary[]> {
  return (await http.get<{departments: DepartmentSummary[]}>('/auth/registration-options')).data.departments
}
export async function register(payload: {username:string;fullName:string;email:string;password:string;requestedDepartmentId:number}): Promise<UserSession> {
  return (await http.post<UserSession>('/auth/register', payload, { headers: await csrfHeaders() })).data
}
export async function refreshProfile(): Promise<void> { authState.user=(await http.get<UserSession>('/auth/me')).data }
export async function updateProfile(payload: {fullName?:string;email?:string}): Promise<void> {
  authState.user=(await http.patch<UserSession>('/auth/me',payload,{headers:await csrfHeaders()})).data
}
