import axios from 'axios'

export const http = axios.create({
  baseURL: '/api',
  timeout: 10_000,
  withCredentials: true,
  headers: {
    Accept: 'application/json',
  },
})

let csrfHeader = 'X-XSRF-TOKEN'
let csrfToken: string | null = null

export async function refreshCsrf(): Promise<void> {
  const response = await http.get<{ headerName: string; token: string }>('/auth/csrf')
  csrfHeader = response.data.headerName
  csrfToken = response.data.token
}

export async function csrfHeaders(): Promise<Record<string, string>> {
  if (!csrfToken) await refreshCsrf()
  return { [csrfHeader]: csrfToken as string }
}

export function clearCsrf(): void { csrfToken = null }

export function readableHttpError(error: unknown): string {
  if (axios.isAxiosError(error)) {
    const data = error.response?.data as { message?: string } | undefined
    return data?.message ?? error.message
  }
  return '请求失败'
}
