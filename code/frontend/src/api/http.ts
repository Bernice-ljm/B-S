import axios from "axios";

export const http = axios.create({
  baseURL: "/api",
  timeout: 10_000,
  withCredentials: true,
  headers: {
    Accept: "application/json",
  },
});

let csrfHeader = "X-XSRF-TOKEN";
let csrfToken: string | null = null;

export async function refreshCsrf(): Promise<void> {
  const response = await http.get<{ headerName: string; token: string }>(
    "/auth/csrf",
  );
  csrfHeader = response.data.headerName;
  csrfToken = response.data.token;
}

export async function csrfHeaders(): Promise<Record<string, string>> {
  if (!csrfToken) await refreshCsrf();
  return { [csrfHeader]: csrfToken as string };
}

export function clearCsrf(): void {
  csrfToken = null;
}

export function readableHttpError(error: unknown): string {
  if (axios.isAxiosError(error)) {
    const data = error.response?.data as { message?: string } | undefined;
    if (data?.message) return data.message;
    if (error.code === "ECONNABORTED") return "请求超时，请稍后重试。";
    if (!error.response) return "暂时无法连接服务器，请检查网络或服务状态。";
    if (error.response.status === 401) return "登录状态已失效，请重新登录。";
    if (error.response.status === 403) return "当前账号无权执行此操作。";
    if (error.response.status >= 500) return "服务暂时不可用，请稍后重试。";
    return "请求未能完成，请检查填写内容后重试。";
  }
  return "请求未能完成，请稍后重试。";
}
